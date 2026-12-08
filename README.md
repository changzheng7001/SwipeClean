# 划图清理 · SwipeClean

一款极简的原生 Android 相册清理工具：像刷卡片一样逐张过照片，**上滑删除、下滑保留、左滑稍后、右滑撤回**。所有判断都在本机完成，删除走系统确认，不联网、无广告、无内购。

- 包名：`com.stepx.swipeclean`
- 语言：Java（纯原生，无第三方依赖，APK 约 33 KB）
- 最低支持：Android 8.0（API 26），targetSdk 34
- 构建：仅需 Android SDK（aapt2 + javac + d8 + zipalign + apksigner），见 `build.sh`

## 功能

### 浏览与手势
- 卡片式单张浏览，图片按**拍摄时间**倒序排列（无拍摄信息时回退到入库时间）
- 上滑 = 标记删除，下滑 = 保留，左滑 = 稍后（进待定队列），右滑 = 撤回上一张
- 拖动 1:1 跟手，旋转随手势变化，方向只在松手时判定
- 下一张卡实时从右侧跟随补位；撤回时按该图原来的状态从对应方向切入（删除自上、保留自下、稍后自左）
- 卡片外区域透明，图片可拖出边界不被裁切

### 筛选
- 日历视图按天显示张数，颜色深浅代表数量
- 粒度可选：按日 / 按周 / 按月
- 类型可选：全部图片 / 仅截图，可与粒度叠加
- 日历可直接切换月份，底部保留「全部图片」快速退出

### 安全删除
- 滑动只是标记，不立即删除
- 删除前弹确认，再经 `MediaStore.createDeleteRequest` 由系统二次确认
- 支持撤销（顶部按钮或右滑），删除后可在系统回收站/最近删除找回
- 第一张时右滑不飞出，弹回原位

## 构建

```bash
bash build.sh          # 产物 build/SwipeClean.apk
```

需要设置 `ANDROID_SDK_ROOT`（默认 `/opt/android-sdk`），签名信息可在脚本内替换为自己的 keystore。

## 项目结构

```
AndroidManifest.xml        Manifest（权限、自适应图标、透明主题）
res/                       图标（矢量自适应图标）、主题、字符串
src/com/stepx/swipeclean/MainActivity.java
                           全部逻辑：相册读取、卡片栈、手势、筛选、删除
build.sh                   无 Gradle 的构建脚本
docs/roadmap.md            时间线、未完成事项、改进方向
```

## 许可证

MIT
