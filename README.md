# miaokongjianshu

**用 Android 手机或手表控制电脑。** 手指滑动就能移动光标，横过手机可以用完整键盘，也能把常用游戏操作排到两只拇指够得着的位置。

[下载最新版](https://github.com/my832/miaokongjianshu/releases/latest) · [查看版本记录](https://github.com/my832/miaokongjianshu/releases)

## 选择安装包

| 设备 | 4.12.2 安装包 | 适合的场景 |
| --- | --- | --- |
| Android 手机 | [miaokongjianshu-phone](https://github.com/my832/miaokongjianshu/releases/download/v4.12.2/miaokongjianshu-phone-v4.12.2.apk) | 触控板、完整键盘、游戏手柄、演示和自定义快捷键 |
| 兼容的 Android / Wear OS 手表 | [miaokongjianshu-watch](https://github.com/my832/miaokongjianshu/releases/download/v4.12.2/miaokongjianshu-watch-v4.12.2.apk) | 抬腕移动光标、轻点选中、演示翻页和媒体控制 |

需要 Android 9 或以上版本、陀螺仪和支持经典蓝牙 HID Device 的系统。电脑端使用系统蓝牙配对，无需额外安装接收程序。部分厂商会限制 HID 功能，系统版本达到要求仍可能无法连接。

## 从三个入口开始

### 触控板

单指移动，轻点单击，双指滚动。打开体感后，转动设备也能移动光标。在「设置 → 灵敏度与手感」调节移动速度、防抖和滚轮方向。

### 键盘

竖屏保留触控区，适合临时输入和快捷键。选择「横屏全键盘」使用功能键、方向键和组合键。打开侧边触控板后，拖动分隔条即可调整宽度。批量发送文本支持英文、数字及半角符号，中文输入可配合电脑端输入法。

### 手柄

点击布局名称选择游戏，进入编辑模式调整按键。全屏下滑动空白区域只移动视角，不触发点击。长按返回键可在横屏编辑。

| 类别 | 内置键鼠布局 |
| --- | --- |
| 射击 | CS2、三角洲行动、无畏契约、Apex 英雄 |
| 动作冒险 | 原神、鸣潮、绝区零 |
| 生存与经营 | 我的世界 Java 版、泰拉瑞亚、星露谷物语 |

预设按电脑端键位设计。若在游戏中改过按键，可以在应用内修改映射，各布局分别保存。

## 第一次连接

1. 在电脑上打开蓝牙设置，让电脑处于可发现状态。
2. 打开 miaokongjianshu，允许附近设备权限。已配对的电脑可直接点选，首次使用可扫描或选择「可被发现」从电脑发起配对。
3. 在两端确认配对，等应用显示已连接，再滑动触控板。

连接中可点「取消」。若连接失败，先确认电脑已唤醒并关闭其他占用蓝牙键鼠服务的应用，再点「重试」。已建立的连接意外断开后会尝试一次回连。

## 本地构建

使用 Android Studio 自带的 JDK 和 Android SDK 36。在仓库根目录运行以下 Windows 命令。

~~~powershell
.\gradlew.bat testPhoneDebugUnitTest testWatchDebugUnitTest
.\gradlew.bat assemblePhoneDebug assembleWatchDebug
~~~

两个构建变体共用 app/src/main。产物分别位于 app/build/outputs/apk/phone/debug 和 app/build/outputs/apk/watch/debug。自行构建的签名可能与发行包不同，覆盖安装前请先确认签名一致。
