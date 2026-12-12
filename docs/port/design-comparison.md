# 只看书 0.2.1 · 方案 B 设计对照

**书架和阅读器的主要布局已还原。** 以设计包的两张原图为准，同尺寸下，续读卡、首排封面上缘、书名和底部导航文字的垂直偏差均在 1 像素以内。《人间词话》正文首字位置一致，首屏同为 14 行，第一章同为 4 页。仍能看出系统栏、字体笔画、部分标点换行和进度数字的差异。

本页的原图和网页源码来自本地设计包 `docs/zhikanshu-design/`，实拍与拼图位于本地交付目录 `artifacts/`。这两个目录均不随公开仓库分发。

[书架原图](../zhikanshu-design/assets/screenshots/bookshelf.jpg) · [阅读原图](../zhikanshu-design/assets/screenshots/reader.jpg) · [方案 B 交互规范](../zhikanshu-design/docs/DESIGN.md) · [配色与初始排版](../zhikanshu-design/assets/design-tokens.json)

## 书架

三列从左到右依次为原稿、调整前的原生界面、调整后的原生界面。两次 MuMu 测试都从首次启动的 7 本书开始。

![书架原稿与两次 MuMu 截图](../../artifacts/0.2.1/screenshots/shelf-comparison.png)

[书架](../../app/src/main/java/app/justread/ui/screens/ShelfScreen.kt)保留三列小封面和四个状态筛选。续读卡的封面调整为 70 × 102 dp，向左倾斜 6°。按[原稿样式](../zhikanshu-design/src/base.css)改了[封面绘制](../../app/src/main/java/app/justread/ui/Components.kt)，包括《人间词话》的分行和圆环、《红楼梦》的竖排书名、作者位置与椭圆线条，以及《西游记》的菱形纹样。[底部导航](../../app/src/main/java/app/justread/ui/screens/ShellScreen.kt)重新校准了留白和位置。

| 采样位置，纵坐标 y | 原图 | 调整前 | 调整后 |
| --- | ---: | ---: | ---: |
| 「书架。」字形顶部 | 110 | 111 | 109 |
| 续读卡底色范围 | 193–363 | 196–366 | 192–362 |
| 第一张封面底色范围 | 442–591 | 441–592 | 443–591 |
| 第一排封面下的书名 | 605 | 602 | 605 |
| 第二排封面内的标题 | 692 | 683 | 693 |
| 浮动导航文字 | 730 | 745 | 731 |

**为什么原图是 21.2%，新书架是 13.0%？** 设计包里的[初始书目](../zhikanshu-design/data/demo-data.json)实际保存了《人间词话》第一章的字符偏移 110，进度字段为 12.96%。按[原型的进度算法](../zhikanshu-design/src/reader.js)，每段间有两个换行，三章选段长度为 572、147、130。原生版按 `110 ÷ 849` 计算并保留一位小数。首次启动显示 13.0%，之后跟随阅读位置变化。部分收录的网络书按完整目录估算，下载章数不会改变全书分母。

## 阅读器

![阅读器原稿与两次 MuMu 截图](../../artifacts/0.2.1/screenshots/reader-comparison.png)

默认纸色为 `#F6EED9`，正文使用宋体风格的 Noto Serif SC，22 sp、1.95 倍行高、左右各 26 dp，段间距 22 dp。打开时上下工具栏隐藏，只显示书名、来源、本章页码和页脚。原稿和原生首屏均显示「人间词话 · 本地书籍」「本章 1 / 4」和 `0%`。页脚按当前页起点计算，书架保留具体字符位置。

| 采样位置 | 原图 | 调整前 | 调整后 |
| --- | ---: | ---: | ---: |
| 第一段首字 `(x, y)` | (71, 96) | (27, 91) | (71, 96) |
| 第二段首字 `(x, y)` | (71, 246) | (72, 232) | (72, 247) |
| 第三段首字 `(x, y)` | (71, 483) | (72, 460) | (72, 484) |
| 末行正文顶部 y | 696 | 677 | 699 |
| 页脚文字顶部 y | 760 | 762 | 762 |

[分页器](../../app/src/main/java/app/justread/reader/Paginator.kt)把首行缩进与原文分开传递。[原生布局](../../app/src/main/java/app/justread/ui/reader/ReaderText.kt)用两字宽的首行边距并补足 Android 末行省略的行距。跨页续行不重复缩进。Android 15 及以上对中文启用字间对齐，英文保留自然词距。重排后，之前的[单词标注](../../artifacts/0.2.1/screenshots/debug-scroll.png)和[原备注](../../artifacts/0.2.1/screenshots/debug-word-edit.png)仍指向同一段原文。

## 复核方法和差异

- 两张 JPG 均为 414 × 828。去掉设备外框，取自左上角 `(27, 19)` 至右下角 `(403, 809)` 的区域，右、下边界不计入，得到 376 × 790。表格使用该区域内的像素坐标，原点在左上。底色按固定列取样，字形按深色像素所在的行测量。压缩和抗锯齿会影响像素边界，表中数值只描述采样点。
- MuMu 上使用独立测试包，将 Compose 容器设为 376 × 790 dp、密度 2，截取对应的 752 × 1580 区域后等比缩小。最终比对的 `app/src/main` 共 134 个文件，只有 `MainActivity.kt` 加了测试尺寸容器。拼图的三列已逐一与原图裁剪和两次设备截图比对。交付 APK 仍使用全屏自适应布局。
- 原稿的模拟设备边框、状态栏和底部手势条由 Android 系统接管。原生字体的笔画、阴影、引号与句读的换行仍有差别，尤其是第三段「采菊东篱下」附近。两张截图不足以给其他页面或所有屏幕尺寸评定像素还原率。
- [全屏暖白书架](../../artifacts/0.2.1/screenshots/installed-warm.png)与[全屏纯白书架](../../artifacts/0.2.1/screenshots/installed-shelf.png)来自实际交付 APK，MuMu 为 360 × 640 dp。短屏会压缩留白，覆盖升级后保留 8 本书及原来的阅读偏好。[小屏阅读首屏](../../artifacts/0.2.1/screenshots/installed-opening.png)沿用已保存的 23 sp，因此同一章分成 5 页。默认书架暖白 `#F7F6F2`，新增纯白 `#FFFFFF` 可独立选择。

![同一进度下的暖白、纯白和夜晚书架](../../artifacts/0.2.1/screenshots/themes.png)

[版本验证](verification-0.2.1.md) · [功能迁移对照](migration.md) · [安装与使用](../../README.md)
