# SukiSU HUI 官方网站

单页静态站点，无构建步骤、无框架、无外部依赖。推送到 `main` 后由 `.github/workflows/deploy-site.yml` 发布到 GitHub Pages。

## 结构

```
site/
├── index.html            单页（hero / 功能 / 热刷入 / 主题 / 捐赠 / 页脚）
├── style.css             主题与动画（含 prefers-reduced-motion 降级）
├── main.js               环境粒子场 + 滚动入场
└── assets/
    ├── logo.png          512×512 透明底
    └── donate-wechat.png 微信收款码
```

## 动态来源

| 效果 | 实现 | 开销 |
|---|---|---|
| 背景粒子场 | 单个 Canvas，44 个粒子，位置由时钟 + 黄金比例种子算出 | 一次 draw，无 DOM 节点 |
| 呼吸圆环 | 同一 Canvas 内两段圆弧 | 与粒子同帧 |
| Logo 漂浮 | CSS `transform` 关键帧，读绘制层 | 不触发重排 |
| 卡片入场 | 一个 `IntersectionObserver`，非滚动监听 | 每卡只触发一次 |
| 主题色块 hover | `transform` + `box-shadow` 过渡 | 可合成 |

页面隐藏时（`visibilitychange`）整个粒子循环停止；系统开启"减少动效"时 Canvas 直接移除、所有动画关闭。

## 部署

1. 仓库 Settings → Pages → Source 选 **GitHub Actions**。
2. 推送 `site/` 下任意文件，或手动触发 `deploy-site`。
3. 访问 `https://<owner>.github.io/<repo>/`。

自定义域名不是必需的：`*.github.io` 子域免费且自带 HTTPS。

## 捐赠

收款码位于 `assets/donate-wechat.png`。替换图片即可更新，无需改 HTML。

站点对捐赠只做展示，不接任何第三方支付 SDK、不采集任何用户信息、不发任何网络请求。
