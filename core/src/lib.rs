//! Kotlin-facing wrappers around `kinema-core`.
//!
//! Only plain records cross the boundary. Every rule lives in `kinema-core`;
//! this crate converts types and adds no policy of its own.

use kinema_core::{
    catalog::ImdbId,
    episode_continuity::{self, AudioFormat, Codec, ReferenceRelease, ReleaseTraits, preselected_count, rank_order},
    sources::{self, DebridKind, FileHint, FileSelection, PlaybackTarget, RemoteFile},
    watch_progress::{self, EpisodeMark, PlaybackObservation},
};

uniffi::setup_scaffolding!();

mod media;

#[derive(Debug, uniffi::Error)]
pub enum CoreError {
    InvalidImdbId,
    InvalidInfoHash,
}

impl std::fmt::Display for CoreError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str(match self {
            Self::InvalidImdbId => "Not a valid IMDb ID.",
            Self::InvalidInfoHash => "Not a valid torrent hash.",
        })
    }
}

impl std::error::Error for CoreError {}

#[derive(Clone, Copy, Debug, uniffi::Enum)]
pub enum Debrid {
    RealDebrid,
    AllDebrid,
}

impl From<Debrid> for DebridKind {
    fn from(value: Debrid) -> Self {
        match value {
            Debrid::RealDebrid => Self::RealDebrid,
            Debrid::AllDebrid => Self::AllDebrid,
        }
    }
}

/// A movie (`season` and `episode` absent) or one series episode.
#[derive(Clone, Debug, uniffi::Record)]
pub struct Target {
    pub imdb_id: String,
    pub season: Option<u32>,
    pub episode: Option<u32>,
}

fn target(value: &Target) -> Result<PlaybackTarget, CoreError> {
    let id = ImdbId::new(value.imdb_id.clone()).map_err(|_| CoreError::InvalidImdbId)?;
    Ok(match (value.season, value.episode) {
        (Some(season), Some(episode)) => PlaybackTarget::Episode {
            series: id,
            season,
            episode,
        },
        _ => PlaybackTarget::Movie(id),
    })
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct DebridFile {
    pub id: String,
    pub path: String,
    pub size: u64,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct IndexerHint {
    pub file_index: Option<u32>,
    pub filename: Option<String>,
}

/// `chosen` is set only for a unique match. Otherwise `error` holds the
/// message to show; the app must not guess a file.
#[derive(Clone, Debug, uniffi::Record)]
pub struct FileChoice {
    pub chosen: Option<u32>,
    pub method: String,
    pub error: Option<String>,
}

/// Picks the one file to play from a debrid torrent, or refuses.
#[uniffi::export]
pub fn choose_file(
    target: Target,
    files: Vec<DebridFile>,
    debrid: Debrid,
    hint: Option<IndexerHint>,
) -> Result<FileChoice, CoreError> {
    let target = self::target(&target)?;
    let files: Vec<RemoteFile> = files
        .into_iter()
        .map(|f| RemoteFile {
            id: f.id,
            path: f.path,
            size: f.size,
        })
        .collect();
    let hint = hint.map(|h| FileHint {
        file_index: h.file_index,
        filename: h.filename,
    });
    let (selection, method) =
        sources::select_file_with_hint(&target, &files, debrid.into(), hint.as_ref());
    let error = selection.error_message().map(str::to_owned);
    let chosen = match selection {
        FileSelection::Unique(index) => u32::try_from(index).ok(),
        FileSelection::Ambiguous(_) | FileSelection::NotFound => None,
    };
    Ok(FileChoice {
        chosen,
        method: method.as_str().to_owned(),
        error,
    })
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct ReleaseInfo {
    pub resolution: Option<String>,
    pub codec: Option<String>,
    pub audio: Option<String>,
    /// Where the release came from: "WEB-DL", "BluRay", "Remux" and so on.
    pub source: Option<String>,
    /// HDR formats the name mentions, best first: "Dolby Vision", "HDR10+",
    /// "HDR10", "HLG". Empty for SDR or when the name says nothing.
    pub hdr: Vec<String>,
    pub languages: Vec<String>,
    pub tracker: Option<String>,
}

/// Display tags for a release. They are hints only, never proof of anything.
#[uniffi::export]
pub fn release_info(name: String, file_name: Option<String>) -> ReleaseInfo {
    let tags = sources::parse_release_tags(&name);
    let traits = ReleaseTraits::parse(&name, file_name.as_deref());
    ReleaseInfo {
        resolution: traits.resolution.map(|r| r.label().to_owned()),
        // The display tags read plain words; the release traits also read split
        // spellings such as "H 265" or "AAC2 0", so they fill any gap.
        codec: tags.codec.map(str::to_owned).or_else(|| {
            traits.codec.map(|c| {
                match c {
                    Codec::H265 => "HEVC",
                    Codec::H264 => "AVC",
                    Codec::Av1 => "AV1",
                    Codec::Vp9 => "VP9",
                    Codec::Xvid => "XviD",
                }
                .to_owned()
            })
        }),
        audio: tags.audio.or_else(|| {
            traits.audio.map(|a| {
                match a {
                    AudioFormat::Aac => "AAC",
                    AudioFormat::Dd => "DD",
                    AudioFormat::Ddp => "DDP",
                    AudioFormat::Dts => "DTS",
                    AudioFormat::DtsHd => "DTS-HD",
                    AudioFormat::TrueHd => "TrueHD",
                    AudioFormat::Flac => "FLAC",
                    AudioFormat::Opus => "Opus",
                }
                .to_owned()
            })
        }),
        source: traits.source.map(|s| s.label().to_owned()),
        hdr: [
            (traits.hdr.dolby_vision, "Dolby Vision"),
            (traits.hdr.hdr10_plus, "HDR10+"),
            (traits.hdr.hdr10, "HDR10"),
            (traits.hdr.hlg, "HLG"),
        ]
        .into_iter()
        .filter_map(|(on, label)| on.then(|| label.to_owned()))
        .collect(),
        languages: tags.languages,
        tracker: tags.tracker,
    }
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Candidate {
    pub info_hash: String,
    pub name: String,
    pub file_index: Option<u32>,
    pub filename: Option<String>,
    pub size: Option<u64>,
    pub seeders: Option<u32>,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Reference {
    pub name: String,
    pub file_name: Option<String>,
    pub size: Option<u64>,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Ranked {
    /// Position in the input list.
    pub index: u32,
    /// Same release group and resolution: may be chosen without asking.
    pub strong: bool,
}

#[derive(Clone, Debug, uniffi::Record)]
pub struct Ranking {
    pub order: Vec<Ranked>,
    pub preselected: u32,
}

/// Orders candidates for the next episode by likeness to the current release.
#[uniffi::export]
pub fn rank_like(reference: Reference, candidates: Vec<Candidate>) -> Result<Ranking, CoreError> {
    let candidates = candidates
        .into_iter()
        .map(|c| {
            Ok(sources::SourceCandidate {
                torrent: sources::TorrentSource {
                    hash: sources::InfoHash::new(c.info_hash)
                        .map_err(|_| CoreError::InvalidInfoHash)?,
                    file_index: c.file_index,
                    filename: c.filename,
                },
                name: c.name,
                quality: None,
                size: c.size,
                seeders: c.seeders,
            })
        })
        .collect::<Result<Vec<_>, CoreError>>()?;
    let reference = ReferenceRelease {
        name: reference.name,
        file_name: reference.file_name,
        size: reference.size,
    };
    let order = rank_order(&reference, &candidates);
    let preselected = u32::try_from(preselected_count(&order)).unwrap_or(0);
    Ok(Ranking {
        order: order
            .into_iter()
            .filter_map(|(index, similarity)| {
                Some(Ranked {
                    index: u32::try_from(index).ok()?,
                    strong: similarity.strong(),
                })
            })
            .collect(),
        preselected,
    })
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct Episode {
    pub season: u32,
    pub episode: u32,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct SeasonCount {
    pub season: u32,
    pub episodes: u32,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct Mark {
    pub season: u32,
    pub episode: u32,
    pub watched: bool,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct Checkpoint {
    pub season: u32,
    pub episode: u32,
    pub updated_at: i64,
}

#[derive(Clone, Copy, Debug, uniffi::Record)]
pub struct Neighbours {
    pub previous: Option<Episode>,
    pub next: Option<Episode>,
}

fn counts(seasons: &[SeasonCount]) -> Vec<(u32, u32)> {
    seasons.iter().map(|s| (s.season, s.episodes)).collect()
}

fn episode(value: (u32, u32)) -> Episode {
    Episode {
        season: value.0,
        episode: value.1,
    }
}

/// Regular episodes either side of `current` (specials have none).
#[uniffi::export]
pub fn neighbours(seasons: Vec<SeasonCount>, current: Episode) -> Neighbours {
    let n = episode_continuity::neighbours_from_counts(
        &counts(&seasons),
        (current.season, current.episode),
    );
    Neighbours {
        previous: n.previous.map(episode),
        next: n.next.map(episode),
    }
}

/// The episode to offer on a series page: the latest unfinished one if any,
/// otherwise the first unwatched after the latest watched one.
#[uniffi::export]
pub fn continue_episode(
    marks: Vec<Mark>,
    checkpoints: Vec<Checkpoint>,
    seasons: Vec<SeasonCount>,
) -> Option<Episode> {
    let resume = watch_progress::latest_resume(
        checkpoints
            .iter()
            .map(|c| ((c.season, c.episode), c.updated_at)),
    );
    resume
        .or_else(|| {
            let marks: Vec<EpisodeMark> = marks
                .iter()
                .map(|m| EpisodeMark {
                    season: m.season,
                    number: m.episode,
                    watched: m.watched,
                })
                .collect();
            watch_progress::next_up(&marks, &counts(&seasons))
        })
        .map(episode)
}

/// Season to open: an explicit choice, else the continue season, else the first.
#[uniffi::export]
pub fn default_season(
    chosen: Option<u32>,
    continue_at: Option<Episode>,
    seasons: Vec<SeasonCount>,
) -> Option<u32> {
    watch_progress::default_season(
        chosen,
        continue_at.map(|e| (e.season, e.episode)),
        &counts(&seasons),
    )
}

/// True at 90% of a known duration.
#[uniffi::export]
pub fn qualifies_watched(position_ms: i64, duration_ms: Option<i64>) -> bool {
    PlaybackObservation::new(position_ms, duration_ms).is_some_and(|o| o.qualifies_watched(false))
}

/// True at 80% of a known duration: time to resolve the next episode.
#[uniffi::export]
pub fn prefetch_due(position_ms: i64, duration_ms: Option<i64>) -> bool {
    PlaybackObservation::new(position_ms, duration_ms).is_some_and(episode_continuity::prefetch_due)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn release_info_names_source_and_hdr_formats() {
        let info = release_info(
            "From.S02.2160p.MGMP.REGRADE.WEBRip.DDP5.1.DV.HDR10Plus.x265-Xan".into(),
            None,
        );
        assert_eq!(info.source.as_deref(), Some("WEBRip"));
        assert_eq!(info.hdr, ["Dolby Vision", "HDR10+"]);
        let sdr = release_info("From.S02E01.2160p.WEB-DL.H265-GGEZ".into(), None);
        assert_eq!(sdr.source.as_deref(), Some("WEB-DL"));
        assert!(sdr.hdr.is_empty());
        let spaced = release_info(
            "FROM 2022 S02E01 Strangers in a Strange Land 2160p MGMP WEB-DL AAC2 0 H 265".into(),
            None,
        );
        assert_eq!(spaced.codec.as_deref(), Some("HEVC"));
        assert_eq!(spaced.audio.as_deref(), Some("AAC"));
    }

    fn file(id: &str, path: &str) -> DebridFile {
        DebridFile {
            id: id.into(),
            path: path.into(),
            size: 1_000,
        }
    }

    #[test]
    fn picks_the_marked_episode_and_refuses_a_guess() {
        let target = Target {
            imdb_id: "tt0903747".into(),
            season: Some(1),
            episode: Some(2),
        };
        let files = vec![
            file("1", "Show/Show.S01E01.mkv"),
            file("2", "Show/Show.S01E02.mkv"),
        ];
        let choice = choose_file(target.clone(), files, Debrid::AllDebrid, None).unwrap();
        assert_eq!(choice.chosen, Some(1));
        let none = choose_file(target, vec![file("1", "a.mkv")], Debrid::AllDebrid, None).unwrap();
        assert!(none.chosen.is_none() && none.error.is_some());
    }

    #[test]
    fn rejects_bad_ids() {
        let target = Target {
            imdb_id: "nope".into(),
            season: None,
            episode: None,
        };
        assert!(choose_file(target, vec![], Debrid::RealDebrid, None).is_err());
    }

    #[test]
    fn watched_threshold_and_next_episode() {
        assert!(qualifies_watched(900, Some(1000)));
        assert!(!qualifies_watched(899, Some(1000)));
        let seasons = vec![
            SeasonCount {
                season: 1,
                episodes: 2,
            },
            SeasonCount {
                season: 2,
                episodes: 3,
            },
        ];
        let n = neighbours(
            seasons,
            Episode {
                season: 1,
                episode: 2,
            },
        );
        assert_eq!(n.next.map(|e| (e.season, e.episode)), Some((2, 1)));
    }
}
