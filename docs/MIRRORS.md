# Mirror fallback for GitHub download hosts

Some networks reach `github.com` and `raw.githubusercontent.com` only through a proxy. When that
proxy is off, the theme store's download step and the module registry's GitHub-hosted updates fail
before a byte arrives. The manager can retry those requests through a public gh-proxy style mirror.

The switch is **Settings → Module behaviour → Use mirror sources (theme store / module registry)**.
It is on by default and is stored under the key `mirror_endpoints_enabled`.

## Prefix shape

A mirror rewrites a URL by **string concatenation**, not by path surgery:

```
https://github.com/owner/repo/releases/download/v1/mod.zip
        ↓  prefix "https://ghfast.top/"
https://ghfast.top/https://github.com/owner/repo/releases/download/v1/mod.zip
```

The original URL, including its own scheme, host, path and query string, is kept intact. That is the
shape every gh-proxy style mirror accepts, and it is why no URL parsing happens on the mirror side:
the original request is the suffix.

## Covered hosts

Only these hosts are ever rewritten. Matching is by exact host equality, never by suffix, so
`github.com.example.net` is not routed through a mirror.

| Host | Used for |
| --- | --- |
| `github.com` | release pages and `releases/download/...` assets |
| `codeload.github.com` | source archives of a tag or branch |
| `raw.githubusercontent.com` | raw files referenced by a registry document |
| `gist.github.com` | gist pages |
| `gist.githubusercontent.com` | raw gist files |
| `objects.githubusercontent.com` | signed release asset redirects |
| `release-assets.githubusercontent.com` | signed release asset redirects |

The list is `Mirrors.COVERED_HOSTS`.

## Fallback order

`Mirrors.candidates(url)` returns a deterministic, de-duplicated list:

1. the original URL, always first;
2. mirrors that already answered in this process, most recently successful first;
3. the remaining built-in mirrors in list order:
   `ghfast.top` → `gh-proxy.com` → `ghproxy.net` → `mirror.ghproxy.com`.

Attempts move to the next candidate only for:

- a connect, TLS-handshake, read or write failure (any `IOException`);
- HTTP 403, 404 or 5xx.

Every other answer — `200`, `206`, `304`, `400`, `401`, `416` — is final and returned to the caller.
A successful response is never re-requested. When a mirror answers, `Mirrors.markWorking` moves its
prefix to the front of the order, so later requests start with the mirror that is known to work on
this network.

Certificate validation, hostname verification and redirect policy stay exactly as the shared
`OkHttpClient` was built. The mirror layer only changes the URL string; it never installs a trust
manager, never disables a check and never follows a `http://` link, because a candidate is only
produced for an absolute `https` URL without user info.

## What is never rewritten

- Theme store catalog, health, token and package requests: their hosts are store mirrors, not GitHub
  download hosts, so `candidates` returns the original URL and the request is unchanged. The store
  token is therefore never sent to a third-party proxy.
- Account and login traffic, uploads and any non-`GET` request.
- Registry ZIP downloads: `DownloadService.downloadVerified` streams the release asset into app
  storage and pins the host allowlist to GitHub, so the URL it is handed is never rewritten.
  Content integrity there comes from the `size` + `sha256` in the registry document, not from the
  host, and that path is left exactly as it was.
- Plain `http://` links and URLs with embedded credentials.

## Store and registry fallbacks

In automatic mode, the theme store tries its built-in service endpoints in regional priority order.
The international endpoint is a fallback for mainland China, and mainland endpoints are fallbacks
when the international endpoint is preferred. Device access is resolved separately for each endpoint.
A manually chosen address or an explicitly configured token stays with its configured source.

The module repository uses the live registry and then its last validated online catalog. With mirrors
enabled, it can also show the official module list bundled in `assets/module_registry/modules.json`
when neither is available. The bundled list is shown as offline data. Module detail and installation
still use the normal registry and download verification paths.

## Adding a mirror

Append one constant to `DECLARED` in `data/net/MirrorEndpoints.kt`:

```kotlin
private val DECLARED: List<MirrorEndpoint> = listOf(
    MirrorEndpoint("ghfast", "https://ghfast.top/", COVERED_HOSTS),
    MirrorEndpoint("ghproxy-com", "https://gh-proxy.com/", COVERED_HOSTS),
    MirrorEndpoint("ghproxy-net", "https://ghproxy.net/", COVERED_HOSTS),
    MirrorEndpoint("ghproxy-mirror", "https://mirror.ghproxy.com/", COVERED_HOSTS),
    MirrorEndpoint("custom", "https://proxy.example/", COVERED_HOSTS),
)
```

Rules the constant must satisfy:

- `id` is a short stable name used only in logs; it is not a URL.
- `prefix` is an absolute `https://` URL ending in `/`. An entry that fails this check is dropped
  when `Mirrors.BUILT_IN` is built, so a typo cannot produce a broken candidate.
- `hosts` is the set of hosts the mirror is willing to serve. `COVERED_HOSTS` covers the GitHub
  set above; a mirror that only proxies `raw.githubusercontent.com` should carry only that host.
- The list is a compile-time constant. There is no runtime way to add a mirror, and no mirror is
  read from settings or from the network.

A mirror whose prefix is a plain `http://` URL is rejected on purpose: the request carries the same
headers as the direct one, and downgrading the scheme would expose the response to the network
between the device and the mirror.

## Where the code is applied

| Path | File | Call |
| --- | --- | --- |
| Theme store catalog (`catalog.json`, ETag revalidation) | `data/repository/ThemeStoreRepository.kt` | `MirrorHttp.fetch` |
| Theme package endpoint selection (`Range: bytes=0-0` probe) | `data/repository/ThemeStoreRepository.kt` | `Mirrors.candidates` + `MirrorHttp.shouldFallBack` |
| Registry index, module list, detail, readme | `data/repository/ModuleRepoRepositoryImpl.kt` | `MirrorHttp.fetchBlocking` |

The answering endpoint is named in logcat under the tag `MirrorFetch` (mirror answers at `I`,
direct answers at `D`) and under `ThemeStore` for package downloads.
