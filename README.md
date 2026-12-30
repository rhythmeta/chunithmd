# CHUNITHM 静态曲库

**[前往 rhymes 客户端](https://github.com/rhythmeta/rhymes)** · [English](README_en.md)

maimaid 和 chunithmd 已合并为 rhymes。下载应用、查看使用说明或反馈客户端问题，请前往 [rhymes](https://github.com/rhythmeta/rhymes)。旧版 chunithmd 的源码保存在 [backup/client 分支](https://github.com/rhythmeta/chunithmd/tree/backup/client)。

## 构建与发布

本仓库的主分支只维护 CHUNITHM 静态资源的构建与发布。[构建器](src/static-bundle/build.ts) 合并 arcade-songs、落雪与 [OTOGE DB](https://github.com/zvuc/otoge-db) 的曲库数据，生成曲库、封面和段位信息。主分支上的 [dan.json](src/static-bundle/dan.json) 或 [dan-history.json](src/static-bundle/dan-history.json) 变更会触发发布。

使用 Node.js 22 和项目指定的 pnpm 版本，在仓库根目录运行以下命令。构建需要联网，产物写入 `static-worker/public/`。

~~~sh
pnpm install --frozen-lockfile
pnpm build:static-bundle
~~~

[GitHub Actions](.github/workflows/build-static-bundle.yml) 每日构建并部署到 Cloudflare，也支持手动触发。

[许可证](LICENSE) · [中文译本](LICENSE.zh-CN)。游戏商标及素材归 SEGA 和相应权利人所有。
