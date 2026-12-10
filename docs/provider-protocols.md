# Provider protocols (reimplementation spec)

What kinema's Rust adapters send and accept, written down so the Kotlin
Android TV client can behave the same way. Source: `ThilinaTLM/kinema` at
commit `1206764` (2026-12-01). Paths below are relative to that repository.

Conventions in this document:

- "Reads `x`" means the code reads that JSON key. Keys the code never reads are
  left out, even if the service sends them.
- "Rejects" means the whole response is treated as an error, not as an empty
  result. kinema never turns a malformed response into an empty list.
- A **successful empty** result (for example `{"streams":[]}`) is valid and
  is not the same as a failure.
- Where the code and the docs (`docs/architecture/providers.md`,
  `crates/kinema-desktop/src/providers/README.md`) disagree, this document
  follows the code and says so.

Sections: 1 shared rules, 2 Cinemeta, 3 TMDB, 4 Torrentio and Peerflix,
5 Real-Debrid, 6 AllDebrid, 7 debrid validity cache, 8 stream to playable
URL, 9 disagreements and surprises.

## 1. Shared rules

### HTTP clients

| Client | Used for | Connect timeout | Total timeout | Redirects | Body cap | User-Agent |
| --- | --- | --- | --- | --- | --- | --- |
| Catalog (`catalog.rs` `open_at`) | Cinemeta | 10 s | 15 s | up to 3, HTTPS only, only to `v3-cinemeta.strem.io` or `cinemeta-catalogs.strem.io` | 2 MiB | `Kinema-Next/0.1 catalog` |
| TMDB (`tmdb.rs` `client_builder`) | TMDB | 10 s | 15 s | none (so the bearer token is never forwarded) | 2 MiB | `Kinema-Next/0.1 TMDB` |
| Provider (`providers/http.rs` `client`) | Torrentio, Peerflix, Real-Debrid, AllDebrid | 8 s | 20 s | none | 4 MiB | `Kinema/0.1` |

Body cap rule (all three): if `Content-Length` is larger than the cap, fail
with "too large" before reading. Otherwise read at most cap + 1 bytes; if more
than the cap arrived, fail with "too large". Then parse JSON; a parse failure is
"malformed".

### Identifiers

- **IMDb ID** (`kinema-core/src/catalog.rs` `ImdbId::new`): literal lowercase
  `tt` followed by at least 7 ASCII digits. No trimming, no case change.
  Anything else (for example `kitsu:123`) is invalid.
- **Info hash** (`kinema-core/src/sources.rs` `InfoHash::new`): exactly 40
  ASCII hex characters, stored lowercase. BitTorrent v1 only; base32 or v2
  hashes are rejected.
- **Search text** (`SearchQuery::new`): trimmed, 1 to 200 Unicode scalar
  values. Case and inner whitespace are kept.

### Cancellation and logging

Every adapter takes a cancel flag, checked before sending, after the headers,
after the body and after parsing. Debrid poll sleeps are 100 ms slices that
check it (`http::pause` = 10 x 100 ms = 1 s). A canceled call never returns
data and is never cached. Never log tokens, magnets, resolved URLs, search
text, response bodies or raw HTTP error text.

## 2. Cinemeta (metadata)

Code: `crates/kinema-desktop/src/catalog.rs` (`search_url`, `parse_search`,
`validate_title`), `catalog_metadata.rs` (`refresh_browse_inner`,
`refresh_details_inner`, `fetch_json`, `DetailsDocument`, `cinemeta_facts`,
`provider_cinemeta`), `catalog_normalized_rich.rs` (`cinemeta`,
`cinemeta_summaries`). `metadata_providers/cinemeta.rs` is only a thin wrapper
that calls `provider_cinemeta`.

- Base URL: `https://v3-cinemeta.strem.io/`
- Auth: none. No credentials or options are sent.
- Every request: `GET`, header `Accept: application/json`.
- `{type}` is `movie` or `series`.

### 2.1 Endpoints

| Purpose | Method and path |
| --- | --- |
| Browse | `GET /catalog/{type}/top/skip={offset}.json` |
| Search | `GET /catalog/{type}/top/search={encoded}.json` |
| Title detail (with episodes) | `GET /meta/{type}/{imdbId}.json` |

**Catalog IDs and genres.** Only the `top` catalog is used, for both types.
The code sends no `genre=` extra and has no Cinemeta genre filter. Genre
filtering exists only for TMDB Discover (section 3.4).

**Browse paging.** The first page is `skip=0`. The next page adds 100
(`coordinator.rs` `next_page`: `+100` for Cinemeta, `+1` page for TMDB). The
grid stops paging when a page is empty or adds no new titles
(`merge_page`: `page.is_empty() || page_start > 0 && titles.len() == page_start`).

**Search encoding.** The whole search text is percent-encoded with
`NON_ALPHANUMERIC` (every byte except `A-Z a-z 0-9` is escaped, including
`-`, `.`, `_`, `~`, space as `%20`). The result is placed in one path segment
without double-encoding. The reason: Stremio reads `&` and `=` as extras
separators even inside the segment. Test evidence:

```
query "a&genre=Action" -> GET /catalog/movie/top/search=a%26genre%3DAction.json
query "a/b?c#雪 %"     -> GET /catalog/movie/top/search=a%2Fb%3Fc%23%E9%9B%AA%20%25.json
```

The UI searches the primary provider once per kind (movie and series),
in parallel.

### 2.2 Browse and search response

Both use the same parser (`parse_search`).

Fields read from each `metas[]` element:

| Field | Type | Rule |
| --- | --- | --- |
| `id` | string, required | must be a valid IMDb ID; at most 64 characters |
| `type` | string, required | must equal the requested `{type}` |
| `name` | string, required | at most 500 characters, no NUL |
| `description` | string, optional | at most 20,000 characters, no NUL |
| `poster` | string, optional | image URL rule (below) |
| `background` | string, optional | image URL rule |
| `logo` | string, optional | image URL rule |
| `genres` | string array, optional | stored as labels |
| `imdbRating` | **string**, optional | blank is ignored; otherwise must parse as a float |

Rejects the whole page when: `metas` is missing or not an array; there are
more than 500 entries; any entry fails a rule above; any `type` differs from
the request; or an `id` appears twice. Because every `id` must be an IMDb ID,
one non-IMDb entry fails the whole page.

**Image URL rule** (`validate_image`): at most 4,096 bytes, no control
characters, parses as a URL, scheme `http` or `https`, has a host, and has no
user or password.

Example:

```json
{"metas":[
  {"id":"tt0133093","type":"movie","name":"The Matrix",
   "poster":"https://images.metahub.space/poster/medium/tt0133093/img",
   "genres":["Action","Sci-Fi"],"imdbRating":"8.7"}
]}
```

### 2.3 Title detail (`/meta`) response

`meta` is required. Fields read from `meta`:

| Field | Type | Rule |
| --- | --- | --- |
| `id` | string, required | must equal the requested IMDb ID exactly |
| `type` | string, required | must equal the requested `{type}` |
| `name` | string, required | at most 500 characters |
| `description` | string, optional | at most 20,000 characters |
| `poster`, `background`, `logo` | string, optional | image URL rule |
| `releaseInfo` | string, optional | at most 200 characters; for example `1999` or `2008–2013` |
| `released` | string, optional | if not blank, its first 10 characters must be a valid `YYYY-MM-DD` |
| `genres` | string array, default `[]` | at most 64; each 1 to 100 characters and not blank |
| `imdbRating` | string (see note) | blank or null is ignored, otherwise parsed as a float |
| `runtime` | string (see note) | `"136 min"` or all digits; read as minutes (movies only for the rich record) |
| `director`, `writer`, `country` | string or array | a string is split on `,` and trimmed |
| `cast` | string array | first 10 names kept |
| `videos` | array | see below |

**`videos` (the episode list).** Read per element:

| Field | Type | Rule |
| --- | --- | --- |
| `season` | u32, required | `0` is allowed (specials) |
| `episode` | u32, required | `0` is rejected |
| `id` | string, optional | kept as an episode IMDb ID only if it is a valid IMDb ID; coordinate strings like `tt0903747:1:2` are ignored |
| `name` | string, optional | at most 500 characters |
| `overview` | string, optional | at most 20,000 characters |
| `released` | string, optional | at most 100 characters, kept as given |
| `thumbnail` | string, optional | image URL rule |

Rules for `videos`: a series must have it (missing is rejected); for a movie,
missing means no episodes and a non-empty list is rejected; `"videos": null`
is rejected for both. At most 20,000 entries; a repeated `(season, episode)`
is rejected. Episodes are sorted by `(season, episode)` after parsing.

**Cross-check:** if `released` gives year Y and the first year in
`releaseInfo` differs from Y, the response is rejected.

**Facts mapping** (`cinemeta_facts`): `imdbRating` becomes `imdb_rating`,
`runtime` becomes `runtime_minutes`, `director` becomes `directors`, `writer`
becomes `writers`, `country` becomes `countries`, `cast` becomes `cast`
(names, no characters), and `releaseInfo` becomes `release_info`. If
`releaseInfo` is a valid date, or `released[..10]` is, it becomes
`release_date` (movie) or `first_air_date` (series).

Example (from the test fixture `DETAILS` in `catalog.rs`):

```json
{"meta":{"id":"tt0903747","type":"series","name":"Breaking Bad",
  "description":"Full overview",
  "poster":"https://images.metahub.space/poster/tt0903747",
  "releaseInfo":"2008–2013","genres":["Drama"],
  "videos":[
    {"season":1,"episode":2,"name":"Second","overview":"Episode two",
     "released":"2008-01-28T00:00:00Z"},
    {"season":1,"episode":1,"name":"Pilot"}]}}
```

### 2.4 Errors

| Condition | Error (`CatalogError`) |
| --- | --- |
| Transport failure or body read failure | `Network` |
| HTTP 404 | `NotFound` |
| Any other non-2xx | `HttpStatus` |
| Body over 2 MiB | `ResponseTooLarge` |
| JSON or validation failure | `InvalidResponse` (`InvalidMetadata` from the rich parser) |
| Cancel flag set | `Canceled` |

When Cinemeta is used for **enrichment** (`provider_cinemeta`), HTTP 404 or a
missing or `null` `meta` means "not found" (`Ok(None)`), not an error.

A failed refresh keeps the saved snapshot and its timestamp unchanged.

## 3. TMDB (metadata)

Code: `crates/kinema-desktop/src/tmdb.rs`, `catalog_normalized_rich.rs`
(`tmdb`, `tmdb_summaries`), `metadata_providers/tmdb.rs`,
`kinema-core/src/discover.rs`. `catalog_normalized_tmdb.rs` only maps parsed
TMDB data into SQLite rows; it makes no HTTP calls.

**Tizen only: two credentials.** The TV app accepts either TMDB credential. A 32-hex-digit value is the v3 API key: it is sent as the `api_key` query parameter, with no `Authorization` header. Anything else is the API Read Access Token, sent as `Authorization: Bearer`. The short key is easier to type with a remote.


- Base URL: `https://api.themoviedb.org/3/`
- Method: always `GET`.
- Auth header: `Authorization: Bearer <user's API Read Access Token>`. The
  user supplies the token; kinema ships none. The token must be 1 to 4,096
  bytes of printable ASCII with no spaces (`is_ascii_graphic`), or the client
  is not built (`InvalidCredential`).
- Every request starts its query with `language=en-US`, then the parameters
  listed below in this order.
- `{kind}` is `movie` for movies and `tv` for series.

### 3.1 Endpoints

| Purpose | Path | Extra query parameters |
| --- | --- | --- |
| Credential check | `authentication` | none |
| IMDb to TMDB ID | `find/{imdbId}` | `external_source=imdb_id` |
| Browse (popular) | `{kind}/popular` | `page` |
| Discover | `discover/{kind}` | see 3.4 |
| Search | `search/{kind}` | `query`, `page`, `include_adult=false` |
| Detail (movie) | `movie/{id}` | `append_to_response=external_ids,credits,release_dates` |
| Detail (series) | `tv/{id}` | `append_to_response=external_ids,aggregate_credits,content_ratings` |
| Similar (movie) | `movie/{id}/similar` | `page` |
| Related (series) | `tv/{id}/recommendations` | `page` |
| Season with episodes | `tv/{seriesId}/season/{n}` | none |

There is **no trending endpoint**. Browse uses `/{kind}/popular`. Discover
with no filters set also calls `/{kind}/popular`.

Example request lines from tests:

```
GET /3/movie/12?language=en-US&append_to_response=external_ids%2Ccredits%2Crelease_dates
GET /3/tv/33?language=en-US&append_to_response=external_ids%2Caggregate_credits%2Ccontent_ratings
```

Query limits checked before sending (`validate_query`): `page` is 1 to 500
for browse, discover, search and similar; `id` is greater than 0; season
number is at most 1,000. Discover filters must be valid for the kind (3.4).

### 3.2 Errors

| Condition | `TmdbError` |
| --- | --- |
| HTTP 401 or 403 | `RejectedCredential`; also sets a flag so the cached client is dropped and the token is read again from the store |
| HTTP 429 | `RateLimited` |
| Other non-2xx | `HttpStatus` |
| Transport or body read failure | `Network` |
| Body over 2 MiB, or more than 20 results on a page | `TooLarge` |
| JSON or validation failure | `Malformed` |
| Query out of range | `InvalidQuery` |

`authentication` must return `{"success": true}`. `false` is treated as
`RejectedCredential`.

### 3.3 Images

Only one size is used: `https://image.tmdb.org/t/p/w500` + path. That applies
to `poster_path`, `backdrop_path`, season `poster_path`, episode `still_path`
and cast `profile_path`. A path is accepted only if it:

- starts with `/` and is 2 to 256 bytes long;
- after the `/`, contains only `A-Z a-z 0-9 _ - .`;
- does not contain `..`;
- ends in `.jpg` or `.png`.

A bad path rejects the whole response. The one exception is a cast
`profile_path`: a bad one is dropped silently.

### 3.4 Discover (`discover/{kind}`)

Used only when at least one filter is set. Parameters in order:

1. `sort_by`:

   | Sort | movie | tv |
   | --- | --- | --- |
   | Popular | `popularity.desc` | `popularity.desc` |
   | TopRated | `vote_average.desc` | `vote_average.desc` |
   | Newest | `primary_release_date.desc` | `first_air_date.desc` |
   | Title | `title.asc` | `name.asc` |

2. `include_adult=false`
3. `page`
4. `with_genres`: genre IDs joined with `,` (ascending, AND semantics), only if
   any are set.
5. Year floor: `primary_release_date.gte` (movie) or `first_air_date.gte` (tv)
   = `{from}-01-01`.
6. Year ceiling, `.lte` with the same prefix: `{to}-12-31` when a year range is
   set. For Newest the ceiling is the earlier of that and today's UTC date. If
   no range is set, Newest still uses today's UTC date as the ceiling.
7. `vote_average.gte={minRating}` if a minimum rating (0 to 10) is set.
8. `vote_count.gte=100` when the sort is TopRated or a minimum rating is set.

Year range is valid when `0 < from <= to <= 9999`. Only these genre IDs are
accepted (`discover.rs`):

- movie: 28 Action, 12 Adventure, 16 Animation, 35 Comedy, 80 Crime,
  99 Documentary, 18 Drama, 10751 Family, 14 Fantasy, 36 History, 27 Horror,
  10402 Music, 9648 Mystery, 10749 Romance, 878 Science Fiction, 10770 TV Movie,
  53 Thriller, 10752 War, 37 Western.
- tv: 10759 Action & Adventure, 16 Animation, 35 Comedy, 80 Crime,
  99 Documentary, 18 Drama, 10751 Family, 10762 Kids, 9648 Mystery, 10763 News,
  10764 Reality, 10765 Sci-Fi & Fantasy, 10766 Soap, 10767 Talk,
  10768 War & Politics, 37 Western.

### 3.5 Page responses (popular, discover, search, similar, recommendations)

Required at the top level: `results` (array), `page` (u32), `total_pages`
(u32).

Fields read from each `results[]` element:

| Field | Type | Use |
| --- | --- | --- |
| `id` | u64, required, greater than 0 | TMDB ID |
| `title` (movie) / `name` (tv) | string, required | trimmed; 1 to 500 characters, not blank |
| `overview` | string, optional | blank becomes absent; at most 20,000 characters |
| `release_date` (movie) / `first_air_date` (tv) | string, optional | blank becomes absent; must be `YYYY-MM-DD` or a 4-digit year |
| `poster_path` | string, optional | image rule |
| `original_title` (movie) / `original_name` (tv), `original_language` | string, optional | extra fields |
| `backdrop_path` | string, optional | image rule |
| `vote_average` (f64), `vote_count` (u64) | optional | TMDB rating (never an IMDb rating) |

Rejects when: there are more than 20 results; `page` is 0, over 500, or
differs from the requested page; `total_pages` is over 1,000,000; results are
non-empty and `total_pages < page`; or an `id` appears twice. The grid stops
paging when `page >= total_pages`.

Control characters other than `\n`, `\r` and `\t` are rejected in all text.

```json
{"page":1,"total_pages":500,"results":[
  {"id":603,"title":"The Matrix","overview":"...","release_date":"1999-03-31",
   "poster_path":"/abc.jpg","vote_average":8.2,"vote_count":100}]}
```

### 3.6 Detail response

The title fields from 3.5 apply. In addition:

| Field | Type | Rule |
| --- | --- | --- |
| `imdb_id` | string, optional | movie top level; blank becomes absent |
| `external_ids.imdb_id` | string, optional | both kinds; blank becomes absent |
| `genres[].name` | required array | at most 100 names, each 1 to 500 characters |
| `backdrop_path` | optional | image rule |
| `seasons[]` | default `[]` | tv only; a movie with seasons is rejected |
| `seasons[].season_number` | u32, required | at most 1,000; unique |
| `seasons[].episode_count` | u32, required | at most 1,000 |
| `seasons[].name`, `.overview`, `.air_date`, `.poster_path`, `.id`, `.vote_average`, `.vote_count` | optional | `air_date` must be a valid date |
| `tagline`, `status`, `original_language`, `runtime` (movie), `last_air_date`, `number_of_seasons`, `number_of_episodes` | optional | extra fields; `status` is kept only if it is one of `Rumored`, `Planned`, `In Production`, `Post Production`, `Released`, `Canceled`, `Returning Series`, `Ended`, `Pilot` |

**IMDb mapping:** if both `imdb_id` and `external_ids.imdb_id` are present and
differ, the response is rejected. The chosen value must be at most 64
characters and a valid IMDb ID. It may be absent; a TMDB title without an
IMDb ID cannot look up streams. Its sources show as unavailable, never guessed.

**Facts** (`tmdb_facts`):

- `vote_average` becomes `tmdb_rating` and `vote_count` becomes
  `tmdb_vote_count`.
- `runtime` (movie, `0` is ignored) becomes `runtime_minutes`. For tv, the
  first value greater than 0 in `episode_run_time[]` is used instead.
- `status`, `release_date`, `first_air_date`, `last_air_date`,
  `original_language` and `tagline` are copied. Null or `""` is skipped.
- `production_companies[].name` becomes studios, `networks[].name` becomes
  networks, and `created_by[].name` becomes creators.
- Directors: `credits.crew[]` (movie) or `aggregate_credits.crew[]` (tv) where
  `job == "Director"`, reading `name`.
- Cast: the first 24 entries of `credits.cast[]` or `aggregate_credits.cast[]`.
  Read `name`, then `character`, or else `roles[0].character`. A blank
  character is dropped. `profile_path` goes through the w500 rule.
- Certification: movie reads
  `release_dates.results[iso_3166_1=="US"].release_dates[].certification` (the
  first non-empty one). Tv reads `content_ratings.results[iso_3166_1=="US"].rating`.

The response must match the request: same kind and same `id`.

Example (test fixture):

```json
{"id":42,"title":"Fixture movie","genres":[],"vote_average":8.4,"vote_count":1234,
 "runtime":121,"external_ids":{"imdb_id":"tt0133093"},
 "credits":{"crew":[{"name":"Fixture director","job":"Director"}],
            "cast":[{"name":"Fixture actor","character":"Hero"}]},
 "release_dates":{"results":[{"iso_3166_1":"US","release_dates":[{"certification":"PG-13"}]}]}}
```

### 3.7 Season response (`tv/{id}/season/{n}`)

| Field | Type | Rule |
| --- | --- | --- |
| `season_number` | u32, required | must equal the requested season |
| `poster_path` | optional | image rule |
| `episodes[]` | required | at most 1,000 |
| `episodes[].season_number` | u32, required | must equal the requested season |
| `episodes[].episode_number` | u32, required | 1 to 1,000; unique |
| `episodes[].name`, `.overview` | optional | blank becomes absent |
| `episodes[].air_date` | optional | blank becomes absent; at most 64 characters |
| `episodes[].still_path` | optional | image rule |
| `episodes[].runtime` | u32, optional | at most 10,000 |
| `episodes[].id`, `.vote_average`, `.vote_count`, `.production_code` | optional | extra fields |

Seasons are fetched lazily, one per request. The series detail gives only
`seasons[]` summaries.

```json
{"season_number":1,"poster_path":"/s1.jpg","episodes":[
  {"season_number":1,"episode_number":1,"name":"Pilot","air_date":"2008-01-20",
   "still_path":"/e1.jpg","runtime":58}]}
```

### 3.8 `find` (IMDb to TMDB)

`GET find/{imdbId}?language=en-US&external_source=imdb_id`. The code reads
`movie_results` (movie) or `tv_results` (series), and the array must be
present.

- 0 results: not found (`None`).
- 1 result: its `id` (u64 greater than 0).
- More than 1 result: rejected (`Malformed`). An ambiguous result never joins
  identities.

For enrichment (`metadata_providers/tmdb.rs`), the code runs `find`, then the
detail request. If the detail's IMDb ID differs from the requested one, it
fails with `IdentityConflict`. If the detail has no IMDb ID, the requested ID
is assigned. With no token, TMDB is inactive (not an error) and is skipped.

```json
{"movie_results":[{"id":603}],"tv_results":[]}
```

## 4. Indexers: Torrentio and Peerflix

Code: `crates/kinema-desktop/src/sources.rs` (`IndexerClient::fetch`,
`parse`, `label_hints`), `kinema-core/src/sources.rs` (types, `InfoHash`).
Client: the provider client (8 s connect, 20 s total, no redirects, 4 MiB,
UA `Kinema/0.1`). No credentials and no addon configuration are sent; the
public default manifests are used.

| Indexer | Base URL |
| --- | --- |
| Torrentio (default) | `https://torrentio.strem.fun/` |
| Peerflix | `https://peerflix.mov/` |

Only one indexer is queried at a time. Results are not merged across indexers.

### 4.1 Request

```
GET {base}stream/movie/{imdbId}.json
GET {base}stream/series/{imdbId}:{season}:{episode}.json
```

Test evidence: `GET /stream/movie/tt0133093.json` and
`GET /stream/series/tt0133093:2:3.json`. The `:` characters are not
percent-encoded. Season and episode are plain decimal numbers with no padding.

### 4.2 Response

`streams` must be an array, or the response is rejected (`Malformed`). More
than 1,000 rows is `TooLarge`. Every row must be a JSON object.

Steps for each row:

1. **Hash.** If `infoHash` is present and not null, it must be a valid
   info hash string, or the whole response is rejected. Otherwise read `url`,
   or else `externalUrl`, as a string. A `magnet:` URL: every `xt` parameter
   starting with `urn:btih:` must be a valid 40-hex hash and all must agree;
   none found rejects the response. Any other URL (a direct link): the row is
   **omitted** (`omitted += 1`). Neither present: the response is rejected.
2. **File index.** Read `fileIdx` from the row, or else from `behaviorHints`.
   It must be a non-negative integer that fits u32, or the response is
   rejected. Null counts as absent. The index is zero-based.
3. **Dedup.** The key is `(hash, fileIdx)`, with absent being its own value.
   A repeat is omitted (`omitted += 1`), and the first occurrence wins.
4. **Release label.** Use the first non-blank of `description`, `title`,
   `name`; if none, `"Torrent"`. Keep at most 8 lines. In each line, keep at
   most 80 words, replace any word containing `://` or starting with `magnet:`
   with `[redacted]`, drop control characters, and cap the line at 512
   characters. Cap the whole label at 512 characters. If the addon `name`
   contains language tags (`parse_release_tags(name).languages` is not empty),
   append `\n` plus up to 128 characters of it.
5. **Quality.** Build one lowercase text from `quality` (structured), addon
   `name` and the release label. If any alphanumeric token equals `4k`, the
   quality is `2160p`. Otherwise use the first of `2160p`, `1080p`, `720p`,
   `480p` found as a substring. Otherwise there is none.
6. **Filename hint.** `behaviorHints.filename`, or else `filename` on the row,
   passed through the same redaction.
7. **Size.** Check the keys `sizebytes`, `size`, `videoSize`, `torrentSize` in
   that order. For each key, look at the row first and then `behaviorHints`;
   null is skipped. The first value found must be a u64, or the response is
   rejected. If none is found, use the `💾` marker (below).
8. **Seeders.** Check `seeders`, then `seed`, the same way. The value must fit
   u32, or the response is rejected. If none is found, use the `👤` marker.

**Marker fallback** (`label_hints`). Look only at the first 2,048 characters
of the release label (before redaction).

- A marker that appears more than once is ignored.
- `👤`: the next whitespace-separated word must be 1 to 10 digits fitting u32.
- `💾`: the next two words are number and unit. Number: digits, optionally
  `.` and 1 to 3 digits, at most 20 characters. Unit: exactly `B`, `KB`
  (10^3), `MB`, `GB`, `TB`, or `KiB` (2^10), `MiB`, `GiB`, `TiB`. Overflow or
  0 gives no value.
- No space is needed after the emoji: `👤331 💾18.45 GB` gives 331 seeders and
  18,450,000,000 bytes.

Structured values always win over markers. All size, seeder and quality data
is an **unverified hint**. It is used for sorting and display only, never to
pick a file or as identity.

Output per candidate: `{hash, file_index?, filename?, name, quality?, size?, seeders?}`,
plus a total `omitted` count.

Example (test fixtures):

```json
{"streams":[
  {"infoHash":"<40 hex>","fileIdx":4,"name":"Torrentio\n1080p",
   "description":"Release.Movie.2026.WEB-DL.x265\n👤 99 💾 2 GB",
   "sizebytes":2147483648,"behaviorHints":{"filename":"Release.Movie.2026.mkv"}},
  {"infoHash":"<40 hex>","fileIdx":4,"name":"Peerflix 🇪🇸 4K",
   "description":"Matrix [4K UHDremux]\nMatrix.mkv\n👤 999 💾 56.19 GB 🌐 Peerflix",
   "seed":14,"sizebytes":60333553090,"quality":"4K"},
  {"url":"magnet:?xt=urn:btih:<40 hex>&dn=x","fileIdx":1},
  {"infoHash":null,"externalUrl":"https://example.invalid/direct"}]}
```

In this example, the second row (same hash and same `fileIdx`) is a
duplicate and is omitted. The last row is a direct URL and is omitted. In
practice, Peerflix sends no `behaviorHints.filename`, only `fileIdx`.

### 4.3 Errors (`SourceError`)

| Condition | Error |
| --- | --- |
| Transport | `Transport` |
| HTTP 429 | `RateLimited` |
| Any other non-2xx (401 and 403 included) | `Service` |
| Body over 4 MiB, or more than 1,000 rows | `TooLarge` |
| Bad JSON, envelope, hash or numeric hint | `Malformed` |
| Cancel | `Canceled` |

Results are cached in SQLite under scope `public-default-v1`, at most 1,000
candidates.

## 5. Real-Debrid

Code: `crates/kinema-desktop/src/providers/real_debrid.rs`, `providers/mod.rs`
(`DebridClient`, `form`, `request`, `resolved`, `SensitiveUrl`),
`providers/http.rs`.

- Base URL: `https://api.real-debrid.com/rest/1.0/`
- Auth: `Authorization: Bearer <API token>` on every request. The token is
  never put in the query string. An empty or whitespace-only token is refused
  before any request (`CredentialRejected`).
- POST bodies are **`application/x-www-form-urlencoded`**, not JSON.
- Polling: at most 30 polls (`http::POLLS`), with a 1 s pause between polls
  (none after the last one).

### 5.1 Endpoints

| Step | Method and path | Body |
| --- | --- | --- |
| Credential check | `GET user` | none |
| Add magnet | `POST torrents/addMagnet` | `magnet=magnet:?xt=urn:btih:{hash}` (form-encoded) |
| Torrent status | `GET torrents/info/{id}` | none |
| Select file | `POST torrents/selectFiles/{id}` | `files={fileId}` (one ID only) |
| Unlock link | `POST unrestrict/link` | `link={link}` |
| Account listing | `GET torrents?limit=5000&page=1` | none |
| Device sign-in (Tizen) | `GET device/code`, `GET device/credentials`, `POST token` under `oauth/v2/` | see 5.8 |

The magnet contains only the hash: no `dn` and no trackers. The hash is
lowercase.

### 5.2 HTTP status mapping (all endpoints)

401 or 403 is `CredentialRejected`. 429 is `RateLimited`. Any other status
outside 2xx is `Service`. `selectFiles` returns 204 with no body; only the
status is checked. `addMagnet` returns 201 in fixtures; any 2xx is accepted.

### 5.3 Credential check

`GET user`. The code reads `id`, which must be a u64 greater than 0, and
`username`, which must be a non-empty string. Otherwise the response is
`Malformed`. Other fields are discarded. A free account passes: this checks
authentication, not premium status.

```json
{"id":123,"username":"someone","email":"...","type":"free"}
```

### 5.4 Prepare (`prepare`)

1. `POST torrents/addMagnet`. Read `id`, which may be a non-empty string or a
   u64. This is the job ID.
2. Poll `GET torrents/info/{id}` up to 30 times. Read `status` (non-empty
   string):
   - `magnet_error`, `error`, `virus`, `dead`: `Failed`.
   - `magnet_conversion`: pause 1 s and poll again; after 30 polls
     `PendingTimeout`.
   - `waiting_files_selection`, `queued`, `downloading`, `downloaded`,
     `compressing`, `uploading`: ready; parse the files and stop.
   - Anything else: `Malformed`.
3. Parse `files[]` (required; more than 4,096 rows is `TooLarge`). Per row:
   `id` (string or u64 whose decimal form is a u64 greater than 0, else
   `Malformed`; a bad ID must never become "all"), `path` (non-empty, at most
   4,096 bytes, usually starting with `/`), `bytes` (u64; missing is
   `UnknownSize`). A duplicate `id` or an empty list is `Malformed`.

Prepare **never selects files**. It returns
`{provider, source, job_id, files[{id, path, size}]}`.

**File ID semantics:** RD file IDs are one-based torrent file indices. An
indexer `fileIdx` (zero-based) corresponds to RD file ID `fileIdx + 1`. Only
Real-Debrid has this relation.

### 5.5 Resolve (`resolve`)

Before any request (`DebridClient::resolve_file`, both providers): the
prepared provider must match (`ProviderMismatch`), `file_id` must be one of the
prepared files (`FileNotFound`), and its size must not be 0 (`UnknownSize`).

Then poll `GET torrents/info/{job}` up to 30 times, 1 s apart:

1. If `status == "waiting_files_selection"` and no selection has been sent
   yet:
   - Parse `files[]` again. The exact `{id, path, bytes}` of the chosen file
     must still be present, or `FileNotFound`.
   - Send `POST torrents/selectFiles/{job}` with `files={id}`, once.
2. If `status == "downloaded"`:
   - Map links to files: take the rows of `files[]` where `selected == 1`, in
     the order they appear. Their count must equal the length of `links[]`,
     or `Malformed`. Pair them by position: the n-th selected row goes with
     `links[n]`. Never pair by file ID or torrent index.
   - Find the row whose `id` equals the chosen file. Its `path` and `bytes`
     must equal the prepared file, or `FileNotFound`. The paired link must be
     a non-empty string. If no selected row matches, the result is
     `FileNotFound`; a job that is already downloaded is never selected again.
   - Send `POST unrestrict/link` with `link={that link}`. Read `download`
     (a non-empty string) and, if present, `filesize` (u64). If `filesize`
     is present and differs from the file size, the result is `Malformed`.
   - Return the `download` URL (see 5.6).
3. Any other non-error status: pause and poll again. After 30 polls the
   result is `PendingTimeout`. The caller retries later; the remote job is
   left in place.

```json
// torrents/info (downloaded)
{"status":"downloaded",
 "files":[{"id":1,"path":"/extra.txt","bytes":20,"selected":0},
          {"id":7,"path":"/season/episode.mkv","bytes":123,"selected":1},
          {"id":9,"path":"/other.mkv","bytes":456,"selected":1}],
 "links":["https://.../episode","https://.../other"]}
// unrestrict/link
{"download":"https://cdn.example/media?token=...","filesize":123}
```

### 5.6 Resolved media (both debrid providers)

`resolved()` builds `identity = {torrent hash, file path, size}`,
`file_name` = text after the last `/` of the path (must be non-empty, else
`Malformed`), and `url` = the link, which must be **HTTPS** with a host, no
user or password and no fragment (else `InvalidUrl`). `expires_at` is always
`None`: neither provider reliably reports link expiry.

### 5.7 Account listing (presence only)

`GET torrents?limit=5000&page=1`. The body must be a top-level array of at
most 5,000 entries; a 204 with no body is an empty account. Read `hash` from
each entry as a valid info hash. This is read-only and never adds a magnet.
RD's instant-availability endpoint is not used.

The TV app keeps only entries whose `status` is `downloaded` (ready to
stream) and marks those sources *In your account*. The set is kept in memory
for two minutes and dropped when the token changes; a failure leaves the
labels off.

### 5.8 Sign-in by device code (Tizen only)

Code: `tizen/app/src/providers/debrid.ts` (`RealDebridDevice`) and
`tizen/app/src/data/deviceSignIn.ts`. The Android app pastes the token from a
phone instead. This is Real-Debrid's OAuth2 "workflow for opensource apps"
(api.real-debrid.com, Authentication).

- Base URL: `https://api.real-debrid.com/oauth/v2/` (not `rest/1.0/`).
- No `Authorization` header on any of these calls.
- Client ID: the shared open-source ID `X245A4XAIBGVM`. Real-Debrid then
  issues a `client_id` and `client_secret` bound to this user, used for the
  token and every refresh.

| Step | Method and path | Parameters |
| --- | --- | --- |
| Get a code | `GET device/code` | query `client_id=X245A4XAIBGVM`, `new_credentials=yes` |
| Check it | `GET device/credentials` | query `client_id=X245A4XAIBGVM`, `code={device_code}` |
| Get a token | `POST token` | form `client_id`, `client_secret` (from the check), `code={device_code}`, `grant_type=http://oauth.net/grant_type/device/1.0` |
| Refresh | `POST token` | form `client_id`, `client_secret`, `code={refresh_token}`, `grant_type=http://oauth.net/grant_type/device/1.0` |

1. `GET device/code`: HTTP status (as 1), then read `device_code` (printable
   ASCII, 1 to 512), `user_code` (1 to 16 letters, digits or `-`),
   `expires_in` (seconds, greater than 0), `interval` (seconds, 5 if absent)
   and `verification_url` (https only, no user info or fragment), or
   `Malformed`.
2. Show `user_code` and `verification_url`, then `GET device/credentials`
   every `interval` seconds, at least 5 and at most 60.
   - Until the user approves the code the service answers with an error, so
     any 4xx other than 429 is "not yet", as is a 2xx without the two fields.
     429 is `RateLimited`; 5xx is `Service`.
   - A 2xx with `client_id` and `client_secret` (both printable ASCII) means
     the code was approved. They are kept for the rest of the sign-in, so a
     failed token request is retried without checking again.
3. `POST token` with the form above. 400, 401 or 403 is `CredentialRejected`
   (the sign-in can't finish; show the error), 429 `RateLimited`, other
   non-2xx `Service`. Read `access_token` and `refresh_token` (printable ASCII),
   `expires_in` (seconds, greater than 0) and, if present, `token_type`, which
   must be `Bearer`; otherwise `Malformed`.
4. Any other failure while polling is tried again at the next poll. Once
   `expires_in` from step 1 runs out, polling stops and the screen shows
   "The code expired" with Get a new code. Leaving the screen stops polling.
5. The caller stores `client_id`, `client_secret`, `access_token` and
   `refresh_token` as secrets and uses `access_token` as the Real-Debrid API
   token (5, `Authorization: Bearer`). To renew it, `POST token` with the
   refresh form; the reply has the same fields and replaces both tokens. The
   docs list the device grant type for refresh as well; that is what is sent.
   None of the codes, credentials or tokens are ever logged.

## 6. AllDebrid

Code: `crates/kinema-desktop/src/providers/all_debrid.rs` plus the shared
`providers/mod.rs` and `providers/http.rs`.

- Base URL: `https://api.alldebrid.com/`
- Auth: `Authorization: Bearer <API key>`. There is no `agent` or `apikey`
  query parameter.
- POST bodies are `application/x-www-form-urlencoded`.
- The HTTP status is checked first (401/403 `CredentialRejected`, 429
  `RateLimited`, other non-2xx `Service`). Only a 2xx body is read as the
  envelope.

### 6.1 Envelope

Every response is `{"status": "...", ...}`:

- `"success"`: return `data`, which is required, or `Malformed`.
- `"error"`: read `error.code`, which must be a string, or `Malformed`.
  - A code starting with `AUTH_` (for example `AUTH_BAD_APIKEY`) is
    `CredentialRejected`.
  - Any other code is `Failed`.
- Anything else is `Malformed`. `error.message` is never read or shown.

### 6.2 Endpoints

| Step | Method and path | Form fields |
| --- | --- | --- |
| Credential check | `GET v4/user` | none |
| Upload magnet | `POST v4/magnet/upload` | `magnets[]=magnet:?xt=urn:btih:{hash}` |
| Status | `POST v4.1/magnet/status` | `id={jobId}` |
| File tree | `POST v4/magnet/files` | `id[]={jobId}` |
| Unlock link | `POST v4/link/unlock` | `link={link}` |
| Delayed link | `POST v4/link/delayed` | `id={delayedId}` |
| Account listing | `POST v4.1/magnet/status` | `status=ready` |
| PIN sign-in (Tizen) | `GET v4.1/pin/get`, `POST v4/pin/check` | see 6.7 |

### 6.3 Credential check

`GET v4/user`, then the envelope. The code reads `data.user.username`, a
non-empty string, and `data.user.isPremium`, which must be a JSON boolean
(the string `"true"` is `Malformed`). A non-premium account passes.

```json
{"status":"success","data":{"user":{"username":"someone","isPremium":false}}}
```

### 6.4 Prepare

1. `POST v4/magnet/upload`. `data.magnets` must be an array of **exactly
   one** element, or `Malformed`. If that element has an `error` key, the
   result is `Failed`. Read `id` (string or u64) as the job ID.
2. Wait on `POST v4.1/magnet/status` with `id={job}`, up to 30 times, 1 s
   apart:
   - Find the row in `data.magnets`. It may be a single object whose `id`
     equals the job, or an array of at most 4,096 entries that contains the
     job. If no row matches, the result is `Malformed`.
   - Read `statusCode` (u64): `4` ready; `0` to `3` still working (poll
     again; after 30 polls `PendingTimeout`); `5` to `15` `Failed`; anything
     else or missing `Malformed`.
3. `POST v4/magnet/files` with `id[]={job}`. Find the row the same way, then
   flatten `files[]`, which is required:
   - Each node has `n` (non-empty name). A node with an `e` key is a folder
     (`e` must be an array, walked recursively); path = parent + `/` + `n`,
     no leading `/`. A node without `e` is a file needing `s` (u64 size;
     missing is `UnknownSize`) and `l` (non-empty link).
   - Depth over 32, more than 4,096 files, or a path over 4,096 bytes is
     `TooLarge`. A duplicate path or an empty result is `Malformed`.
   - **File IDs are synthetic**: `"0"`, `"1"`, ... in depth-first order.
     They are only local ordinals. Links are never used as IDs and never
     leave the adapter. An indexer `fileIdx` is never mapped to these IDs.

```json
{"status":"success","data":{"magnets":[{"id":"42","files":[
  {"n":"season","e":[
    {"n":"one.mkv","s":123,"l":"https://alldebrid.com/f/..."},
    {"n":"two.mkv","s":456,"l":"https://alldebrid.com/f/..."}]}]}]}}
```

This gives `[{id:"0", path:"season/one.mkv", size:123}, {id:"1", path:"season/two.mkv", size:456}]`.

### 6.5 Resolve

1. Run the checks from 5.5.
2. Fetch `v4/magnet/files` again and flatten it. Find the file by **path and
   size**, not by ID. If there is no match, the result is `FileNotFound`.
3. `POST v4/link/unlock` with `link={l}`. If `data.filesize` is present and
   differs from the file size, the result is `Malformed`.
   - If `data.link` is a string, return it as the URL (5.6 rules).
   - Otherwise read `data.delayed` (string or u64), which is required, and
     poll `POST v4/link/delayed` with `id={delayed}` up to 30 times. Wait
     **5 s before each poll**, including the first, so the maximum wait is
     about 150 s. Read `data.status` (u64):
     - `1`: still processing.
     - `2`: ready; read `data.link`, a non-empty string.
     - `3`: `Failed`.
     - Anything else: `Malformed`.
   - After 30 polls: `PendingTimeout`.

```json
{"status":"success","data":{"link":"https://cdn.example/two","filesize":456}}
{"status":"success","data":{"delayed":1234}}
{"status":"success","data":{"status":2,"link":"https://cdn.example/renewed"}}
```

### 6.6 Account listing

`POST v4.1/magnet/status` with `status=ready`, then the envelope. The API
docs show `data.magnets` as an array, but the service sends an object keyed
by magnet ID, so both are accepted; a missing `magnets` is an empty account.
Read `hash` from each entry (present in practice, though the docs leave it
out) and keep those with `statusCode` 4 (Ready). This is read-only; upload
and the deprecated instant-availability endpoint are not used for presence.
The TV app caches the set as for Real-Debrid (5.7).

### 6.7 Sign-in by PIN (Tizen only)

Code: `tizen/app/src/providers/debrid.ts` (`AllDebridPin`) and
`tizen/app/src/data/pinSignIn.ts`. The Android app pastes the key from a phone
instead.

| Step | Method and path | Form fields |
| --- | --- | --- |
| Get a PIN | `GET v4.1/pin/get` (no key) | none |
| Check it | `POST v4/pin/check` (no key) | `pin={pin}`, `check={check}` |

1. `GET v4.1/pin/get`: HTTP status, then the envelope. Read `pin` (1 to 16
   letters or digits), `check`, `expires_in` (seconds, 600 in practice) and
   `base_url` (where to type the PIN, https only), all required, or
   `Malformed`. `user_url` is not used.
2. Show the PIN and `base_url`, then `POST v4/pin/check` every 5 s. The body
   is read before the HTTP status, since an expired PIN may come with a non-2xx
   status and an error envelope.
   - `data.activated: true` with `apikey` (printable ASCII, non-empty) saves the
     key as the `all_debrid` secret and runs the credential check (6.3).
   - `data.activated: false` keeps polling; its `expires_in` counts down.
   - Error code `PIN_EXPIRED` or `PIN_INVALID`, or `expires_in` reaching 0,
     shows "The code expired" with Get a new code. Any other failure is tried
     again at the next poll.
3. Leaving the screen stops polling. The PIN, the check token and the key are
   never logged.

## 7. Debrid validity cache

Code: `kinema-core/src/debrid_cache.rs` (policy), `providers/cache.rs`
(`CachedDebrid` wraps `DebridClient`). **In memory only**: never on disk, in
SQLite or in logs.

- **Keys.** A torrent key is `(provider, AccountScope, infoHash)`. A URL key is
  `(provider, AccountScope, {hash, filePath, size})`. `AccountScope` is a local
  counter, never a token or a token hash.
- **Scope.** Saving or deleting any debrid credential (both before and after
  the keyring write), switching account, or any `CredentialRejected` from a
  client of the current scope clears both caches and increments the scope.
  Read the scope **before** reading the token. Work from an older scope cannot
  read, insert or reset.
- **Bounds.** At most 32 torrents for 5 minutes each, and at most 64 URLs.
  When full, expired entries are removed first, then the least recently used.
- **URL lifetime** (`url_deadline`): 4 minutes when the provider gives no
  expiry (always, today). Otherwise the earlier of expiry minus 60 s and
  15 minutes; not cached if under 30 s remain or the wall clock is unavailable.
  A URL served from the cache gets `expires_at` = its cache deadline.
- **Only successes are cached.** Errors, cancellation included, never are.
- **Prepare.** A cache hit requires the same provider and an identical
  `TorrentSource` (hash, `fileIdx` and filename). The entry is then marked
  `reused`.
- **Resolve.** Return a live cached URL for the identity if there is one.
  Otherwise record the selection on the job. An RD job that was reused and
  already selected a different file cannot serve this one
  (`job_serves_file`; AllDebrid jobs serve every file): prepare again without
  the cache, find exactly one file with the same path and size, resolve it.
  `FileNotFound` or `Failed` drops the job and its URLs; if that job had been
  reused, prepare once more without the cache and resolve again.
- `forget_file(identity)` drops one URL. `forget_torrent(hash)` drops the job
  and all of its URLs.

## 8. From a chosen stream to a playable URL

Code: `crates/kinema-desktop/src/app.rs` (`AppAction::Prepare`,
`AppAction::PlayFile`, `play_prepared`), `controllers/coordinator.rs`
(`prepare`), `controllers/play_session.rs` (`after_prepare`),
`kinema-core/src/sources.rs` (`select_file_with_hint`, `select_file`).

1. **Sources.** Fetch the indexer for the `PlaybackTarget`: either
   `Movie(imdb)` or `Episode{series imdb, season, episode}`. The result is a
   list of candidates (section 4). The user picks one, or the release-matching
   logic picks a strong match.
2. **Prepare** (`AppAction::Prepare`): read the cache scope, then the debrid
   token; wrap the client in `CachedDebrid`; call `prepare(candidate.torrent)`.
3. **Pick the file** with `select_file_with_hint(target, files, provider,
   hint{fileIdx, filename})`:
   1. **Index (RD only).** Files whose ID equals `fileIdx + 1`. With a hint
      filename, the file must also pass the hint-path rule (below). With no
      filename (Peerflix), the file's own name must carry exactly the target
      `SxxExx` or `NxNN` marker (movies: any eligible video). Exactly one
      match becomes the index choice.
   2. **Filename.** Compare the hint's basename, case-insensitively, with each
      file's basename, among files passing the hint-path rule. One match:
      choose it. Several: the index choice if it is among them, otherwise
      Ambiguous.
   3. **Index choice alone**, if the filename gave no match.
   4. **Heuristic** (`select_file`): eligible videos only. A movie accepts any
      video; an episode needs exactly one standalone marker equal to the
      target. One match is Unique, several Ambiguous, none NotFound.

   An eligible video has one of these extensions: `mkv`, `mp4`, `avi`, `m4v`,
   `mov`, `webm`, `ts`, `m2ts`, `mpg`, `mpeg`, `wmv`, `flv`, `ogv`. A path
   with a `sample`, `samples`, `trailer` or `trailers` token is excluded.

   Marker parsing: a `v<n>` revision is allowed (`S01E05v2`); a resolution
   is not a marker (`1920x1080`: season side of 3+ digits or episode side of
   4+); multi-episode names are refused (`S01E01E02`, `S01E01-02`, or a marker
   followed by a bare number).

   Hint-path rule: the file is an eligible video, and for episodes its marker,
   if present, equals the target. An unnumbered name is allowed only if it has
   no marker-like token at all.

   Size and list position are never used as a tie-breaker. Anything other than
   Unique shows the message "Couldn't identify the file in this torrent — try
   another stream." There is no file picker and no "largest file" guess.
4. **Play** (`PlayFile`): the requested `file_id` must equal the preparation's
   selected file ID. Call `resolve_file(prepared, file_id)`. The resolved
   HTTPS URL goes only to the local media service. It is never given directly
   to a player, logged or persisted.
5. **Renewal** (when the media service finds the URL stale or rejected):
   `forget_file(identity)`, then `resolve_file` again. On `FileNotFound` or
   `Failed`: `forget_torrent(hash)`, `prepare(source)` again, require exactly
   one file with the same path and size (else identity mismatch), resolve it.

   Job IDs and file IDs are not promised to stay the same across
   preparations. Identity is `hash + path + size`. Remote jobs are never
   deleted.

## 9. Code and docs disagreements, and surprises

- **Form bodies, not JSON.** Every Real-Debrid and AllDebrid POST
  (`addMagnet`, `selectFiles`, `unrestrict/link`, `magnet/upload`,
  `magnet/status`, `magnet/files`, `link/unlock`, `link/delayed`) sends
  `application/x-www-form-urlencoded`. AllDebrid uses bracketed array names:
  `magnets[]` for upload and `id[]` for files. Status and delayed use a plain
  `id`.
- **AllDebrid status is POST.** The adapter posts `v4.1/magnet/status` with
  `id` while preparing, but uses `GET v4.1/magnet/status` with no body for
  the account listing.
- **AllDebrid errors on non-2xx.** An `AUTH_*` envelope is recognized only on a
  2xx response. With HTTP 401 or 403 the status alone gives
  `CredentialRejected`. Any other non-2xx gives `Service`, and its envelope is
  never read.
- **Docs: "500 titles per page".** `providers.md` lists "500 titles per page"
  under metadata limits. In the code that is Cinemeta's `MAX_RESULTS` (500).
  TMDB rejects more than **20** results per page (`TooLarge`).
- **Docs: "provider's minimum intervals".** The docs say readiness polls respect
  the provider's minimum intervals. In the code, RD `torrents/info` and AD
  `magnet/status` are polled every 1 s (30 polls, about 30 s). Only AD
  `link/delayed` waits 5 s per poll.
- **Cinemeta numeric fields.** `cinemeta_facts` accepts `imdbRating` and
  `runtime` as either numbers or strings. The rich parser that runs first
  (`CinemetaRichDto`) types both as `Option<String>`, so a numeric
  `imdbRating` or `runtime` in a `/meta` response fails the whole detail with
  `InvalidMetadata`. Page summaries also require `imdbRating` as a string.
  Treat both as strings in Kotlin, as Cinemeta sends them today
  (`"8.7"`, `"136 min"`).
- **Cinemeta genres.** No Cinemeta genre catalogs are used, only `top` with
  `skip` and `search` extras.
- **TMDB series directors.** For tv the code reads `aggregate_credits.crew[].job`.
  TMDB's aggregate credits use a `jobs[]` array instead, so series directors
  are likely always empty. This is a likely gap in the Rust code; copy it
  knowingly.
- **TMDB trending.** There is no trending call. "Browse" is `/{kind}/popular`.
- **Whole-response rejection.** One invalid row rejects the whole response in
  every adapter. Examples: an indexer row with a bad `infoHash` or a negative
  `fileIdx`; a Cinemeta search hit with a non-IMDb `id` or a different `type`;
  a TMDB poster path that is not `.jpg` or `.png`. Only direct-URL indexer
  rows and duplicate `(hash, fileIdx)` rows are skipped and counted.
- **Small strict points:** TMDB `find` with several results is an error, not
  "take the first". RD `selectFiles` returns 204 with no body (do not parse
  JSON) and `addMagnet` returns 201 (accept any 2xx). AD `isPremium` must be a
  JSON boolean, and AD upload must return exactly one magnet.
