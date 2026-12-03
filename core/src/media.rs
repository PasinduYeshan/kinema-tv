//! Track labels, track carry-over and subtitle search rules from `kinema-core`.
//!
//! Plain conversions only, like the rest of the bridge.

use crate::{CoreError, Target};
use kinema_core::{
    subtitle_languages,
    subtitle_search::{self, SubtitleResult, SubtitleTarget},
    subtitles::{self, SubtitleCandidate},
    tracks::{self, CarryTrack, MediaNames, TrackCarry, TrackFacts, TrackRole},
};

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum Role {
    Audio,
    Subtitle,
}

impl From<Role> for TrackRole {
    fn from(value: Role) -> Self {
        match value {
            Role::Audio => Self::Audio,
            Role::Subtitle => Self::Subtitle,
        }
    }
}

/// One audio or subtitle track as the player reports it. `codec` uses mpv's
/// names ("subrip", "eac3"); `source` names where an added file came from.
#[derive(Clone, Debug, uniffi::Record)]
pub struct Track {
    pub id: i64,
    pub role: Role,
    pub title: Option<String>,
    pub lang: Option<String>,
    pub codec: Option<String>,
    pub channels: Option<u32>,
    pub selected: bool,
    pub external: bool,
    pub forced: bool,
    pub hearing_impaired: bool,
    pub source: Option<String>,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct TrackLabel {
    pub primary: String,
    pub detail: Option<String>,
}

/// Menu labels for tracks of one role, in order. `title` is what is playing,
/// used only to shorten added files' names.
#[uniffi::export]
pub fn track_labels(
    role: Role,
    tracks: Vec<Track>,
    title: Option<String>,
    episode_name: Option<String>,
) -> Vec<TrackLabel> {
    let facts: Vec<TrackFacts<'_>> = tracks
        .iter()
        .map(|t| TrackFacts {
            id: t.id,
            title: t.title.as_deref(),
            lang: t.lang.as_deref(),
            codec: t.codec.as_deref(),
            channels: t.channels,
            external: t.external,
            forced: t.forced,
            hearing_impaired: t.hearing_impaired,
            source: t.source.as_deref(),
        })
        .collect();
    let names = title.as_deref().map(|title| MediaNames {
        title,
        episode_name: episode_name.as_deref(),
    });
    tracks::track_labels(role.into(), &facts, names)
        .into_iter()
        .map(|l| TrackLabel {
            primary: l.primary,
            detail: l.detail,
        })
        .collect()
}

fn carry(tracks: &[Track]) -> Vec<CarryTrack<'_>> {
    tracks
        .iter()
        .map(|t| CarryTrack {
            id: t.id,
            role: t.role.into(),
            lang: t.lang.as_deref(),
            selected: t.selected,
            external: t.external,
            forced: t.forced,
            hearing_impaired: t.hearing_impaired,
        })
        .collect()
}

/// Track IDs to select; `None` leaves the player's own choice.
#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct TrackPlan {
    pub audio: Option<i64>,
    pub subtitle: Option<i64>,
}

/// Carries the audio and subtitle choice of the previous file (`previous`) to
/// the tracks of the next one, by language and the forced and SDH flags.
#[uniffi::export]
pub fn carry_tracks(previous: Vec<Track>, next: Vec<Track>) -> TrackPlan {
    let plan = TrackCarry::capture(&carry(&previous)).plan(&carry(&next));
    TrackPlan {
        audio: plan.audio,
        subtitle: plan.subtitle,
    }
}

/// Readable English name for a language code; `None` for "und" and the like.
#[uniffi::export]
pub fn language_name(code: String) -> Option<String> {
    tracks::language_name(&code)
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Language {
    pub code: String,
    pub name: String,
}

/// Languages offered for selection, in display order.
#[uniffi::export]
pub fn common_languages() -> Vec<Language> {
    subtitle_languages::common_codes()
        .map(|code| Language {
            code: code.to_owned(),
            name: subtitle_languages::display_name(code),
        })
        .collect()
}

/// Validated, deduplicated, ordered languages; English when none are usable.
#[uniffi::export]
pub fn normalize_languages(codes: Vec<String>) -> Vec<String> {
    subtitle_languages::SubtitleLanguages::new(codes.iter().map(String::as_str))
        .unwrap_or_default()
        .to_vec()
}

/// What OpenSubtitles is asked for. `series_imdb` is set for an episode.
#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct SubtitleSearchTarget {
    pub imdb: u32,
    pub season: Option<u32>,
    pub episode: Option<u32>,
}

#[uniffi::export]
pub fn subtitle_target(target: Target) -> Result<Option<SubtitleSearchTarget>, CoreError> {
    let playback = crate::target(&target)?;
    Ok(
        SubtitleTarget::from_playback(&playback).map(|t| match t {
            SubtitleTarget::Movie { imdb } => SubtitleSearchTarget {
                imdb,
                season: None,
                episode: None,
            },
            SubtitleTarget::Episode {
                series_imdb,
                season,
                episode,
            } => SubtitleSearchTarget {
                imdb: series_imdb,
                season: Some(season),
                episode: Some(episode),
            },
        }),
    )
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Subtitle {
    pub file_id: u64,
    pub language: String,
    pub release: String,
    pub file_name: Option<String>,
    pub download_count: u64,
    pub hearing_impaired: bool,
    pub foreign_parts_only: bool,
    pub ai_translated: bool,
    pub machine_translated: bool,
    pub from_trusted: bool,
    pub moviehash_match: bool,
    pub format: Option<String>,
}

impl From<Subtitle> for SubtitleResult {
    fn from(s: Subtitle) -> Self {
        Self {
            file_id: s.file_id,
            language: s.language,
            release: s.release,
            file_name: s.file_name,
            download_count: s.download_count,
            hearing_impaired: s.hearing_impaired,
            foreign_parts_only: s.foreign_parts_only,
            ai_translated: s.ai_translated,
            machine_translated: s.machine_translated,
            from_trusted: s.from_trusted,
            moviehash_match: s.moviehash_match,
            format: s.format,
        }
    }
}

impl From<SubtitleResult> for Subtitle {
    fn from(s: SubtitleResult) -> Self {
        Self {
            file_id: s.file_id,
            language: s.language,
            release: s.release,
            file_name: s.file_name,
            download_count: s.download_count,
            hearing_impaired: s.hearing_impaired,
            foreign_parts_only: s.foreign_parts_only,
            ai_translated: s.ai_translated,
            machine_translated: s.machine_translated,
            from_trusted: s.from_trusted,
            moviehash_match: s.moviehash_match,
            format: s.format,
        }
    }
}

/// Orders search results for display (preferred languages first, then hash
/// match, human translation, trusted uploader, downloads) and drops machine
/// translations.
#[uniffi::export]
pub fn rank_subtitles(results: Vec<Subtitle>, languages: Vec<String>) -> Vec<Subtitle> {
    subtitle_search::rank_results(results.into_iter().map(Into::into).collect(), &languages)
        .into_iter()
        .map(Into::into)
        .collect()
}

/// The OpenSubtitles movie hash, or `None` for a file under 64 KiB or wrong slices.
#[uniffi::export]
pub fn movie_hash(size: u64, head: Vec<u8>, tail: Vec<u8>) -> Option<u64> {
    subtitle_search::movie_hash(size, &head, &tail)
}

/// Bytes read from each end of a file for [`movie_hash`].
#[uniffi::export]
pub fn movie_hash_chunk() -> u32 {
    subtitle_search::MOVIE_HASH_CHUNK as u32
}

/// Whether a downloaded subtitle may be loaded: `None` when it may, otherwise
/// the reason to show.
#[uniffi::export]
pub fn subtitle_rejection(extension: Option<String>, size: u64) -> Option<String> {
    subtitles::admit_subtitle(SubtitleCandidate {
        extension: extension.as_deref(),
        is_file: true,
        size,
    })
    .err()
    .map(|r| {
        match r {
            subtitles::SubtitleRejection::NotSubtitle | subtitles::SubtitleRejection::NotFile => {
                "That file isn't a subtitle format Kinema can load."
            }
            subtitles::SubtitleRejection::Empty => "The subtitle file is empty.",
            subtitles::SubtitleRejection::TooLarge => "The subtitle file is too large.",
        }
        .to_owned()
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn track(id: i64, role: Role, lang: &str, selected: bool) -> Track {
        Track {
            id,
            role,
            title: None,
            lang: Some(lang.into()),
            codec: None,
            channels: None,
            selected,
            external: false,
            forced: false,
            hearing_impaired: false,
            source: None,
        }
    }

    #[test]
    fn labels_lead_with_the_language_and_number_duplicates() {
        let labels = track_labels(
            Role::Subtitle,
            vec![track(1, Role::Subtitle, "eng", false), track(2, Role::Subtitle, "en", false)],
            None,
            None,
        );
        assert_eq!(labels[0].primary, "English 1");
        assert_eq!(labels[1].primary, "English 2");
        assert_eq!(labels[0].detail.as_deref(), Some("Built-in"));
    }

    #[test]
    fn carry_matches_language_not_id() {
        let previous = vec![track(1, Role::Audio, "jpn", true), track(2, Role::Subtitle, "eng", true)];
        let next = vec![
            track(10, Role::Audio, "eng", true),
            track(11, Role::Audio, "ja", false),
            track(12, Role::Subtitle, "en", false),
        ];
        let plan = carry_tracks(previous, next);
        assert_eq!(plan.audio, Some(11));
        assert_eq!(plan.subtitle, Some(12));
    }

    #[test]
    fn languages_normalize_and_target_parses() {
        assert_eq!(normalize_languages(vec!["FRE".into(), "en".into(), "fr".into()]), ["fr", "en"]);
        assert_eq!(normalize_languages(vec![]), ["en"]);
        let t = subtitle_target(Target {
            imdb_id: "tt0903747".into(),
            season: Some(1),
            episode: Some(2),
        })
        .unwrap()
        .unwrap();
        assert_eq!((t.imdb, t.season, t.episode), (903747, Some(1), Some(2)));
        assert!(subtitle_rejection(Some("srt".into()), 10).is_none());
        assert!(subtitle_rejection(Some("exe".into()), 10).is_some());
    }
}
