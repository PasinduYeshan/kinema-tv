// Public API of the kinema-core port, shaped like the bridge in core/src/lib.rs
// and core/src/media.rs.
export { KINEMA_CORE_COMMIT } from './PIN'
export { CoreError, type CoreErrorVariant } from './errors'
export {
  chooseFile,
  releaseInfo,
  type Debrid,
  type DebridFile,
  type FileChoice,
  type FileSelectionMethod,
  type IndexerHint,
  type ReleaseInfo,
  type Target,
} from './sources'
export { rankLike, type Candidate, type Ranked, type Ranking, type Reference } from './episodes'
export {
  continueEpisode,
  defaultSeason,
  qualifiesWatched,
  type Checkpoint,
  type Episode,
  type Mark,
  type SeasonCount,
} from './progress'
export { commonLanguages, iso639_1, languageName, type Language } from './languages'
export { carryTracks, trackLabels, type Role, type Track, type TrackLabel, type TrackPlan } from './tracks'
export {
  movieHash,
  movieHashChunk,
  rankSubtitles,
  subtitleRejection,
  subtitleTarget,
  type Subtitle,
  type SubtitleSearchTarget,
} from './subtitles'
