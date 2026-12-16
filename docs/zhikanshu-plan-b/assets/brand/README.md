# 只看书 · 翻页如飞

品牌与开发包版本：1.4.0 · 2026-12-12（Asia/Shanghai）

## 设计

白色纸页向右上舒展，左右大小和角度不同。冰蓝折面保留翻页的含义，蓝色向蓝紫色轻微过渡的背景让图形更轻快。图案不含文字，可作为独立 App 标记使用。

## 文件

- `app-icon-1024.png`：完整正方形主图，背景不透明。
- `app-icon-{size}.png`：1024、512、256、192、180、128、96、72、64、48、32 px 的 PNG。
- `originals/app-icon-original.png`：1254×1254 的生成原图。
- `preview.html`：明暗背景和常用尺寸预览。
- `brand-manifest.json`：尺寸、来源与 PNG 校验值。
- `PROMPTS.txt`：内置图像生成工具使用的完整原始提示词。

## 接入

128 px PNG 已内嵌到 `src/brand.js` 的 `window.ZKS_BRAND.icon`，供 App 页头、个人页、设计工作台和 favicon 使用。常用显示尺寸为 28 px 和 60 px；重新构建后的独立 HTML 不依赖外站图片。

更换图片时同时更新品牌目录及 `src/brand.js`。素材导出脚本只处理功能 SVG、主题变量与归档数据，不覆盖本目录。各 PNG 仅按比例重采样，未重新绘制图案。

Logo 以 PNG 位图交付，不包含 SVG 矢量源稿或原生平台的图标配置。接入 Android/iOS 时使用完整方图，并由项目的图标流程应用对应蒙版；保留白色主图与四周空间。功能 SVG 图标与 App Logo 分开维护。
