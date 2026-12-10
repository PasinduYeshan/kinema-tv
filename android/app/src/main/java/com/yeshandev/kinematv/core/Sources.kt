// Ported from kinema-core (https://github.com/ThilinaTLM/kinema), Apache-2.0,
// at commit 120676497f344f53793897942c1da4b25d1d17d4. See docs/upstream.md.
package com.yeshandev.kinematv.core

/** Picks the one file to play from a debrid torrent, or refuses. */
fun chooseFile(target: Target, files: List<DebridFile>, debrid: Debrid, hint: IndexerHint?): FileChoice = TODO()

/** Display tags for a release. They are hints only, never proof of anything. */
fun releaseInfo(name: String, fileName: String?): ReleaseInfo = TODO()

/** Orders candidates for the next episode by likeness to the current release. */
fun rankLike(reference: Reference, candidates: List<Candidate>): Ranking = TODO()
