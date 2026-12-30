# CHUNITHM static catalog

**[Get the rhymes app](https://github.com/rhythmeta/rhymes)** · [简体中文](README.md)

maimaid and chunithmd have merged into [rhymes](https://github.com/rhythmeta/rhymes). Visit that repository for downloads, documentation and app issues. The [backup/client branch](https://github.com/rhythmeta/chunithmd/tree/backup/client) preserves the original chunithmd source.

## Build and publish

The main branch maintains the CHUNITHM static asset pipeline. The [builder](src/static-bundle/build.ts) combines arcade-songs, LXNS and [OTOGE DB](https://github.com/zvuc/otoge-db) for the catalog, jackets and courses. Changes to [dan.json](src/static-bundle/dan.json) or [dan-history.json](src/static-bundle/dan-history.json) on the main branch trigger publication.

Use Node.js 22 and the pnpm version specified in this repository. Run these commands from the repository root with network access. Output goes to `static-worker/public/`.

~~~sh
pnpm install --frozen-lockfile
pnpm build:static-bundle
~~~

[GitHub Actions](.github/workflows/build-static-bundle.yml) builds and deploys to Cloudflare daily and supports manual runs.

[License](LICENSE) · [Chinese translation](LICENSE.zh-CN). Game trademarks and assets belong to SEGA and their respective owners.
