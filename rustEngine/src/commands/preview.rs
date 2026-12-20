use grammers_client::types::photo_sizes::PhotoSize;
use grammers_client::types::{Downloadable, Media};
use grammers_client::Client;
use grammers_tl_types as tl;
use base64::{Engine as _, engine::general_purpose};

use crate::TelegramState;
use crate::bandwidth::BandwidthManager;
use crate::commands::utils::{resolve_peer, data_dir, cache_dir};

const PREVIEW_CACHE_MAX_FILES: usize = 30;
const PREVIEW_CACHE_MAX_TOTAL_BYTES: u64 = 80 * 1024 * 1024;

fn prune_preview_cache(cache_dir: &std::path::Path) {
    let read_dir = match std::fs::read_dir(cache_dir) {
        Ok(entries) => entries,
        Err(_) => return,
    };
    let mut files: Vec<(std::path::PathBuf, std::time::SystemTime, u64)> = Vec::new();
    for entry in read_dir.flatten() {
        let path = entry.path();
        if !path.is_file() {
            continue;
        }
        if let Ok(meta) = entry.metadata() {
            let modified = meta.modified().unwrap_or(std::time::SystemTime::UNIX_EPOCH);
            files.push((path, modified, meta.len()));
        }
    }
    files.sort_by_key(|(_, modified, _)| *modified);
    let mut total_bytes: u64 = files.iter().map(|(_, _, len)| *len).sum();
    while files.len() > PREVIEW_CACHE_MAX_FILES || total_bytes > PREVIEW_CACHE_MAX_TOTAL_BYTES {
        if let Some((path, _, len)) = files.first().cloned() {
            let _ = std::fs::remove_file(&path);
            total_bytes = total_bytes.saturating_sub(len);
            files.remove(0);
        } else {
            break;
        }
    }
}

pub async fn cmd_get_preview(
    message_id: i32,
    folder_id: Option<i64>,
    state: &TelegramState,
    bw: &BandwidthManager,
) -> Result<String, String> {
    let cache_dir = cache_dir(state)?.join("previews");
    if !cache_dir.exists() {
        let _ = std::fs::create_dir_all(&cache_dir);
    }
    prune_preview_cache(&cache_dir);
    log::info!("Using preview cache dir: {:?}", cache_dir);
    log::info!("Preview Request: msg_id={}", message_id);
    let client_opt = { state.client.lock().await.clone() };
    if client_opt.is_none() {
        return Ok("".to_string());
    }
    let client = client_opt.unwrap();

    let peer = resolve_peer(&client, folder_id, &state.peer_cache).await?;
    let messages = client.get_messages_by_id(&peer, &[message_id])
        .await.map_err(|e| e.to_string())?;
    let target_message = messages.into_iter().flatten().next();

    if let Some(msg) = target_message {
        if let Some(media) = msg.media() {
            let ext = match &media {
                Media::Document(d) => {
                    let mut e = std::path::Path::new(d.name())
                        .extension()
                        .map(|s| s.to_string_lossy().to_string())
                        .unwrap_or_default();
                    if e.is_empty() {
                        if let Some(mime) = d.mime_type() {
                            e = match mime {
                                "image/jpeg" => "jpg".to_string(),
                                "image/png" => "png".to_string(),
                                "video/mp4" => "mp4".to_string(),
                                _ => "bin".to_string(),
                            };
                        } else {
                            e = "bin".to_string();
                        }
                    }
                    e
                },
                Media::Photo(_) => "jpg".to_string(),
                _ => "bin".to_string(),
            };
            let folder_key = folder_id
                .map(|id| id.to_string())
                .unwrap_or_else(|| "home".to_string());
            let save_path = cache_dir.join(format!("{}_{}.{}", folder_key, message_id, ext));
            let save_path_str = save_path.to_string_lossy().to_string();

            let file_ready = if save_path.exists() {
                log::info!("File ({}) exists in cache.", message_id);
                true
            } else {
                let size = match &media {
                    Media::Document(d) => d.size() as u64,
                    Media::Photo(_) => 1024 * 1024,
                    _ => 0,
                };
                log::info!("Downloading preview... Size: {}", size);
                if let Err(e) = bw.can_transfer(size) {
                    log::warn!("Bandwidth limit hit for preview: {}", e);
                    false
                } else {
                    match client.download_media(&media, &save_path_str).await {
                        Ok(_) => {
                            log::info!("Preview download complete.");
                            bw.add_down(size);
                            prune_preview_cache(&cache_dir);
                            true
                        },
                        Err(e) => {
                            log::error!("Preview Download Error: {}", e);
                            false
                        }
                    }
                }
            };
            if file_ready {
                let lower_ext = ext.to_lowercase();
                if ["jpg", "jpeg", "png", "gif", "webp", "bmp", "svg"].contains(&lower_ext.as_str()) {
                    log::info!("Converting image to Base64...");
                    match std::fs::read(&save_path) {
                        Ok(bytes) => {
                            let b64 = general_purpose::STANDARD.encode(&bytes);
                            let mime = match lower_ext.as_str() {
                                "png" => "image/png",
                                "gif" => "image/gif",
                                "webp" => "image/webp",
                                "bmp" => "image/bmp",
                                "svg" => "image/svg+xml",
                                _ => "image/jpeg",
                            };
                            return Ok(format!("data:{};base64,{}", mime, b64));
                        },
                        Err(e) => {
                            log::error!("Failed to read file for base64: {}", e);
                            return Ok(save_path_str);
                        }
                    }
                }
                log::info!("Returning path preview: {}", save_path_str);
                return Ok(save_path_str);
            }
        }
    }
    Err("File not found or failed to download".to_string())
}

pub async fn cmd_clean_cache(
    state: &TelegramState,
) -> Result<(), String> {
    let cache_dir = cache_dir(state)?.join("previews");
    if cache_dir.exists() {
        let _ = std::fs::remove_dir_all(cache_dir);
    }
    Ok(())
}

const THUMB_MAX_BYTES: usize = 4 * 1024 * 1024;
const ORIGINAL_IMAGE_MAX_BYTES: usize = 12 * 1024 * 1024;
const GET_FILE_CHUNK_BYTES: i32 = 512 * 1024;

fn mime_for_extension(ext: &str) -> &'static str {
    match ext.to_ascii_lowercase().as_str() {
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "bmp" => "image/bmp",
        _ => "image/jpeg",
    }
}

fn base64_data_url(bytes: &[u8], mime: &str) -> String {
    format!(
        "data:{};base64,{}",
        mime,
        general_purpose::STANDARD.encode(bytes)
    )
}

fn looks_like_image(bytes: &[u8]) -> bool {
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF {
        return true; // JPEG
    }
    if bytes.len() >= 8 && bytes[..8] == [0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A] {
        return true; // PNG
    }
    if bytes.len() >= 6 && (&bytes[..6] == b"GIF87a" || &bytes[..6] == b"GIF89a") {
        return true; // GIF
    }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return true; // WebP
    }
    false
}

/// Pick the medium `"m"` thumbnail (roughly 320px box) for grid/list tiles,
/// falling back to the next closest standard size when `"m"` is absent.
fn select_thumbnail(thumbs: &[PhotoSize]) -> Option<&PhotoSize> {
    fn usable(thumb: &PhotoSize) -> bool {
        // Vector `Path` thumbs (animated stickers) are not raster images.
        !matches!(thumb, PhotoSize::Empty(_) | PhotoSize::Path(_)) && thumb.size() > 0
    }

    for preferred in ["m", "x", "s", "y", "w"] {
        if let Some(found) = thumbs
            .iter()
            .find(|thumb| thumb.photo_type().as_str() == preferred && usable(thumb))
        {
            return Some(found);
        }
    }
    thumbs
        .iter()
        .filter(|thumb| usable(thumb))
        .max_by_key(|thumb| thumb.size())
}

/// Fetch thumbnail bytes with an explicit `upload.GetFile` request. Document
/// covers resolve to `InputDocumentFileLocation`; photo thumbs resolve to
/// `InputPhotoFileLocation`. Falls back to grammers' DownloadIter (which also
/// performs cross-DC auth migration) if the direct request cannot be served.
async fn download_thumbnail(client: &Client, thumb: &PhotoSize) -> Option<Vec<u8>> {
    if let Some(data) = thumb.to_data() {
        if looks_like_image(&data) {
            return Some(data);
        }
    }

    let location = match thumb.to_raw_input_location()? {
        loc @ tl::enums::InputFileLocation::InputDocumentFileLocation(_) => loc,
        loc @ tl::enums::InputFileLocation::InputPhotoFileLocation(_) => loc,
        _ => return None,
    };

    if let Some(bytes) = fetch_via_get_file(client, &location).await {
        if looks_like_image(&bytes) {
            return Some(bytes);
        }
    }

    let mut download = client.iter_download(thumb);
    let mut bytes = Vec::new();
    loop {
        match download.next().await {
            Ok(Some(chunk)) => {
                bytes.extend_from_slice(&chunk);
                if bytes.len() >= THUMB_MAX_BYTES {
                    break;
                }
            }
            Ok(None) => break,
            Err(err) => {
                log::debug!("Thumbnail DownloadIter failed: {}", err);
                return None;
            }
        }
    }
    if looks_like_image(&bytes) { Some(bytes) } else { None }
}

async fn fetch_via_get_file(
    client: &Client,
    location: &tl::enums::InputFileLocation,
) -> Option<Vec<u8>> {
    let mut offset: i64 = 0;
    let mut bytes = Vec::new();
    loop {
        let request = tl::functions::upload::GetFile {
            precise: false,
            cdn_supported: false,
            location: location.clone(),
            offset,
            limit: GET_FILE_CHUNK_BYTES,
        };
        let response = client.invoke(&request).await.ok()?;
        let file = match response {
            tl::enums::upload::File::File(file) => file,
            tl::enums::upload::File::CdnRedirect(_) => return None,
        };
        let received = file.bytes.len();
        if received == 0 {
            break;
        }
        bytes.extend_from_slice(&file.bytes);
        if received < GET_FILE_CHUNK_BYTES as usize || bytes.len() >= THUMB_MAX_BYTES {
            break;
        }
        offset += received as i64;
    }
    if bytes.is_empty() { None } else { Some(bytes) }
}

async fn download_original_image(
    client: &Client,
    media: &Media,
    mime: &str,
) -> Option<(Vec<u8>, &'static str)> {
    let ext = match mime {
        "image/png" => "png",
        "image/gif" => "gif",
        "image/webp" => "webp",
        "image/bmp" => "bmp",
        _ => "jpg",
    };
    let mut download = client.iter_download(media);
    let mut bytes = Vec::new();
    loop {
        match download.next().await {
            Ok(Some(chunk)) => {
                bytes.extend_from_slice(&chunk);
                if bytes.len() > ORIGINAL_IMAGE_MAX_BYTES {
                    return None;
                }
            }
            Ok(None) => break,
            Err(err) => {
                log::debug!("Original image DownloadIter failed: {}", err);
                return None;
            }
        }
    }
    if bytes.is_empty() {
        None
    } else {
        Some((bytes, ext))
    }
}

/// Extract tile artwork for photos and video/image documents.
/// - Photos use the medium `"m"` PhotoSize (or closest fallback).
/// - Videos pull JPEG cover bytes from `Document.thumbs`; `None` when absent.
async fn thumbnail_bytes_for_media(
    client: &Client,
    media: &Media,
) -> Option<(Vec<u8>, &'static str)> {
    match media {
        Media::Photo(photo) => {
            let thumbs = photo.thumbs();
            let thumb = select_thumbnail(&thumbs)?;
            let bytes = download_thumbnail(client, thumb).await?;
            Some((bytes, "jpg"))
        }
        Media::Document(document) => {
            let mime = document.mime_type().unwrap_or("");
            let is_video = mime.starts_with("video/");
            let is_image = mime.starts_with("image/");
            if !is_video && !is_image {
                return None;
            }

            let thumbs = document.thumbs();
            if let Some(thumb) = select_thumbnail(&thumbs) {
                if let Some(bytes) = download_thumbnail(client, thumb).await {
                    if !bytes.is_empty() {
                        return Some((bytes, "jpg"));
                    }
                }
            }

            if is_video {
                // Video documents without thumbs have no cover to show.
                return None;
            }
            download_original_image(client, media, mime).await
        }
        _ => None,
    }
}

/// Get a small thumbnail for inline display in file cards and media tiles.
/// Returns a base64 data URL, or an empty string when no thumbnail is available.
pub async fn cmd_get_thumbnail(
    message_id: i32,
    folder_id: Option<i64>,
    state: &TelegramState,
) -> Result<String, String> {
    // Check if thumbnail already in cache
    let cache_dir = data_dir(state)?.join("thumbnails");
    if !cache_dir.exists() {
        let _ = std::fs::create_dir_all(&cache_dir);
    }

    // Check for any cached thumbnail for this message
    if let Ok(entries) = std::fs::read_dir(&cache_dir) {
        for entry in entries.flatten() {
            let name = entry.file_name().to_string_lossy().to_string();
            if name.starts_with(&format!("{}.", message_id)) {
                if let Ok(bytes) = std::fs::read(entry.path()) {
                    if !looks_like_image(&bytes) {
                        continue;
                    }
                    let ext = name.rsplit('.').next().unwrap_or("jpg");
                    let mime = mime_for_extension(ext);
                    return Ok(base64_data_url(&bytes, mime));
                }
            }
        }
    }

    // No cache, need to fetch from Telegram
    let client_opt = { state.client.lock().await.clone() };
    if client_opt.is_none() {
        return Ok("".to_string());
    }
    let client = client_opt.unwrap();

    let peer = resolve_peer(&client, folder_id, &state.peer_cache).await?;
    let messages = client
        .get_messages_by_id(&peer, &[message_id])
        .await
        .map_err(|e| e.to_string())?;
    if let Some(message) = messages.into_iter().flatten().next() {
        if let Some(media) = message.media() {
            if let Some((bytes, ext)) = thumbnail_bytes_for_media(&client, &media).await {
                let save_path = cache_dir.join(format!("{}.{}", message_id, ext));
                if let Err(err) = std::fs::write(&save_path, &bytes) {
                    log::debug!("Failed to cache thumbnail for {}: {}", message_id, err);
                }
                let mime = mime_for_extension(ext);
                return Ok(base64_data_url(&bytes, mime));
            }
        }
    }

    Ok("".to_string())
}
