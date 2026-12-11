# 妙控键鼠

将 Android 手机或 Wear OS 手表作为电脑的蓝牙键鼠、触控板与手柄。手机端还提供电视遥控、演示翻页和自定义快捷键。

## 功能

- 经典蓝牙 HID 键盘与鼠标，连接已配对的电脑
- 陀螺仪空中鼠标和触控板，支持灵敏度、防抖与方向校准
- 屏幕键盘、快捷键、文本输入和长按按键
- 可自定义的游戏手柄布局，支持摇杆和按键映射
- 手机端的电视遥控、演示遥控和快捷操作
- Windows Wi-Fi 接收端，供无法使用经典 HID 的设备选择

## 蓝牙连接

在应用的蓝牙页选择已配对的电脑即可连接。首次连接可在蓝牙页扫描附近设备，选择电脑并确认系统配对。也可以先在系统蓝牙设置里配对，再回应用选择电脑。

应用通过前台服务注册 Android 经典 Bluetooth HID Device，切换应用页面时连接由服务继续维持。能否使用取决于设备系统和蓝牙协议栈对 HID Device 的支持情况。

Wi-Fi 接收端位于 pc_receiver 目录。Windows 电脑需要 Python。运行目录中的“启动电脑鼠标接收端.bat”，并允许 Windows 防火墙提示。手机和电脑需要连接同一个局域网。

## 下载

手机与手表安装包发布在 [GitHub Releases](https://github.com/my832/WatchGyroTouchpad/releases)。

## 本地构建

需要 Android Studio 和 Android SDK。项目使用 Gradle Wrapper，源码要求 JDK 17。

Windows PowerShell 构建命令

    .\gradlew.bat testPhoneDebugUnitTest testWatchDebugUnitTest
    .\gradlew.bat assemblePhoneDebug assembleWatchDebug

APK 输出到

- app/build/outputs/apk/phone/debug/
- app/build/outputs/apk/watch/debug/

## 项目结构

- app/src/main/java/com/watch/gyrotouchpad/hid 蓝牙 HID 连接和输入报告
- app/src/main/java/com/watch/gyrotouchpad/sensor 陀螺仪采样与滤波
- app/src/main/java/com/watch/gyrotouchpad/ui 手机与手表界面
- pc_receiver Windows Wi-Fi 鼠标接收端

当前版本：4.10.6。
