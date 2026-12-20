# ESP32-S3 Android 自动化硬件桥（智控 S3）固件与烧录文档

本文档参考开源项目 [`onehumanbeing/esp32-iphone-agent`](https://github.com/onehumanbeing/esp32-iphone-agent)（**Eyes 视觉 + Hands 物理控制 + Brain 大模型决策** 三层解耦架构），针对 **Android + Type-C + 本地部署多模态大模型（Ollama / vLLM / LM Studio / llama.cpp）** 场景进行全新设计与实现。

与 iOS 版本使用 *AirPlay 镜像 + AssistiveTouch + BLE* 不同，本方案充分利用 Android 原生 **USB Host (OTG)** 与 **MediaProjection 投屏捕获** 能力，将 ESP32-S3 枚举为 **USB 复合设备（CDC 串口控制通道 + HID 鼠标 + HID 绝对触控笔/Digitizer + HID 键盘 + Consumer Control 系统键）**，实现 **单根 Type-C 线缆即插即用、无需 Root、无需 ADB、无需开启 USB 调试** 的物理级闭环自动化控制。

---

## 一、架构对比与系统拓扑

### 1.1 iOS 原版 vs Android 智控 S3 对比

| 模块 | `esp32-iphone-agent` (iOS) | 智控 S3 (`S3Agent` Android) |
| :--- | :--- | :--- |
| **Eyes（视觉输入）** | iOS AirPlay 镜像至 ESP32-S3 | Android 原生 `MediaProjection` 前台捕获（可降采样 JPEG + 帧差校验） |
| **Hands（物理输出）** | ESP32-S3 USB HID Mouse/Keyboard + AssistiveTouch | ESP32-S3 **复合 USB 设备**：HID 相对鼠标 + **HID 绝对触控笔(Digitizer)** + HID 键盘 + Consumer Control（Home/Back） |
| **控制链路** | NimBLE-Arduino (BLE) 优先队列控制 | **主用：同线 USB CDC-ACM 串口（零配对延迟 < 2ms）**<br>**备用：NimBLE-Arduino BLE 控制通道** |
| **Brain（决策核心）** | OpenAI 兼容视觉大模型 | 本地部署 VLM（Ollama / LM Studio / vLLM / llama.cpp，局域网 HTTP） |
| **闭环校验** | 捕获时间戳 + 画面变化比对 | 每步执行后计算感知帧差率（Screen Diff %）防止空点/未响应 |

### 1.2 系统连接拓扑

```text
+-------------------------------------------------------------------+
|                        局域网 / 本机主机                            |
|   本地 VLM 服务 (Ollama / LM Studio / vLLM / llama.cpp)            |
|   OpenAI 兼容接口: http://192.168.x.x:11434/v1/chat/completions    |
+---------------------------------+---------------------------------+
                                  ^
                                  | HTTP/JSON (Base64 JPEG <-> Action JSON)
                                  v
+-------------------------------------------------------------------+
|                     Android 被控端 / 主控一体机                     |
|  +-----------------------+  +------------------+  +------------+  |
|  | MediaProjection (Eyes)|  | AgentEngine (脑) |  | Room 日志库 |  |
|  +-----------------------+  +------------------+  +------------+  |
|                                       |                           |
|                         UsbManager (CDC-ACM TX/RX)                |
+---------------------------------------+---------------------------+
                                        |
                                  Type-C 数据线 (OTG)
                                        |
+---------------------------------------v---------------------------+
|                   ESP32-S3 开发板 (智控 S3 硬件桥)                  |
|   USB Composite (VID: 0x303A, PID: 0x8231)                        |
|   ├── USB CDC-ACM 虚拟串口   <-- 接收 JSON/ASCII 指令，回传 ACK/STAT |
|   ├── USB HID 相对鼠标       <-- 归零校准、微移、单击、拖拽滑动       |
|   ├── USB HID 绝对触控屏     <-- 0..32767 绝对坐标直达（推荐模式）    |
|   ├── USB HID 键盘          <-- ASCII 输入、Enter、Backspace、方向键 |
|   └── USB Consumer Control  <-- 系统 HOME / BACK 物理键            |
|   (可选) NimBLE-Arduino GATT <-- 纯 HID 供电分离场景下的无线控制通道 |
+-------------------------------------------------------------------+
```

> **提示（双手机 vs 单手机模式）**
> - **一体机模式**：直接在被控 Android 手机上安装 **智控 S3** App，通过一根 Type-C 线直连 ESP32-S3。ESP32-S3 通过 USB 注入硬件级触摸/按键事件，App 负责 `MediaProjection` 截屏与请求局域网本地大模型。
> - **分离调试模式**：也可以通过 BLE 通道（手机 A/电脑发指令 -> ESP32-S3 -> Type-C 插入被控手机 B）。

---

## 二、硬件选型与接线说明

### 2.1 推荐物料清单 (BOM)

| 器件 | 推荐型号 | 参考价格 | 说明 |
| :--- | :--- | :---: | :--- |
| 主控芯片板 | **Seeed Studio XIAO ESP32-S3** 或 **ESP32-S3-DevKitC-1 (N16R8)** | ¥35 - ¥50 | **必须带 ESP32-S3 原生 USB OTG 引脚 (GPIO19/GPIO20)**；双 Type-C 版本（DevKitC-1）调试更方便 |
| 数据线 | **USB-C to USB-C 全功能数据线**（短线 15cm 最佳） | ¥10 - ¥20 | ⚠️ 必须是 **支持数据传输的线材**，不能用纯充电线 |
| 转接头（可选） | USB-C 公头转母头带 PD 边充边用拓展坞 | ¥25 - ¥40 | 长时间自动化运行建议给 Android 设备外接供电 |

### 2.2 ESP32-S3-DevKitC-1 双口说明

- **`UART` 口**（接 CH343/CP2102 桥接芯片）：用于电脑首次烧录与 `Serial0` 调试日志查看。
- **`USB` 口**（直连 ESP32-S3 原生 `GPIO19 D- / GPIO20 D+`）：**插入 Android 手机的 Type-C 口**，承载 Composite HID + CDC 控制协议。
- **XIAO ESP32-S3** 只有一个 Type-C 口（原生 USB）：烧录时接电脑，运行时直接插手机即可；按住 `BOOT` 再上电可强制进入下载模式。

---

## 三、通信协议规范（与 App `Esp32Protocol.kt` 完全一致）

控制通道默认采用 **换行符分隔（`\n`）的紧凑 JSON 协议**（同时兼容简洁文本命令便于串口调试工具手测）。波特率 `115200 8N1`（USB CDC 模式下速率自适应）。

### 3.1 下行指令（Android -> ESP32-S3）

| 指令 `cmd` | JSON 示例 | 说明 |
| :--- | :--- | :--- |
| `ping` | `{"cmd":"ping"}` | 心跳检测，返回固件版本、模式、在线状态 |
| `status` | `{"cmd":"status"}` | 查询累计动作数、游标坐标、当前 HID 模式 |
| `mode` | `{"cmd":"mode","value":"abs"}` | 切换坐标模式：`"abs"`（绝对触控）或 `"rel"`（相对鼠标） |
| `home_cursor` | `{"cmd":"home_cursor"}` | 相对鼠标归零（连续发送 `(-127,-127)` 将光标顶到左上角 `(0,0)`） |
| `wiggle` | `{"cmd":"wiggle"}` | 微移指针测试硬件握手（左右轻微晃动） |
| `move` | `{"cmd":"move","dx":12,"dy":-8}` | 相对移动鼠标指针（单次范围 `-127..127`，固件自动分片） |
| `tap` | `{"cmd":"tap","x":500,"y":750,"mode":"abs"}` | 点击归一化坐标 `x,y ∈ [0,1000]`；`mode="rel"` 时按屏幕像素缩放 |
| `click` | `{"cmd":"click","button":1}` | 在当前指针位置点击（`1=左键, 2=右键, 4=中键`） |
| `swipe` | `{"cmd":"swipe","x1":500,"y1":800,"x2":500,"y2":250,"ms":380,"mode":"abs"}` | 按住并平滑拖拽滑动，持续 `ms` 毫秒 |
| `type` | `{"cmd":"type","text":"hello world"}` | 逐字符 USB HID 键盘输入（支持可打印 ASCII 及 `\n`, `\t`） |
| `key` | `{"cmd":"key","code":"ENTER"}` | 发送特殊按键：`ENTER`/`BACKSPACE`/`TAB`/`ESC`/`UP`/`DOWN`/`LEFT`/`RIGHT`/`SPACE`/`DELETE`/`DEL_ALL` |
| `home` | `{"cmd":"home"}` | Consumer Control：`AC Home`（返回 Android 桌面） |
| `back` | `{"cmd":"back"}` | Consumer Control：`AC Back`（触发 Android 返回） |
| `recents` | `{"cmd":"recents"}` | 组合键 `Alt + Tab`（切换最近任务） |
| `notify` | `{"cmd":"notify"}` | 顶部下滑打开通知栏 |
| `reset` | `{"cmd":"reset"}` | 释放所有按键与触点，归零内部状态 |

### 3.2 上行响应（ESP32-S3 -> Android）

```json
{"ok":true,"cmd":"ping","fw":"s3-agent-1.0.0","usb":true,"ble":true,"mode":"abs","tx":42,"ts":18234}
{"ok":true,"cmd":"tap","x":500,"y":750,"mode":"abs","ts":18590}
{"ok":false,"cmd":"type","err":"empty_text","ts":19012}
```

---

## 四、完整固件代码（Arduino-ESP32 + TinyUSB）

建议目录结构（与 `esp32-iphone-agent` 的 `hardware/hid_bridge` 对齐）：

```text
hardware/
├── hid_bridge/
│   ├── hid_bridge.ino         # 主入口：初始化 USB/BLE、命令调度与心跳
│   ├── hid_protocol.h         # JSON/文本命令解析与序列化（零重依赖）
│   ├── usb_hid_controller.h   # TinyUSB 复合 HID：绝对触控笔 + 相对鼠标 + 键盘 + Consumer Control
│   └── ble_bridge.h           # 可选 NimBLE-Arduino GATT 控制服务（兼容双模无线）
├── platformio.ini             # PlatformIO 构建配置（可选）
├── build.sh                   # arduino-cli 一键编译脚本
└── flash.sh                   # 自动探测串口并一键烧录脚本
```

### 4.1 `hardware/hid_bridge/usb_hid_controller.h`

```cpp
#pragma once
#include <Arduino.h>
#include "USB.h"
#include "USBHID.h"
#include "USBHIDMouse.h"
#include "USBHIDKeyboard.h"
#include "USBHIDConsumerControl.h"

// 自定义 Report ID（避免与系统标准 Mouse/Keyboard/Consumer 冲突）
static constexpr uint8_t REPORT_ID_ABS_TOUCH = 0x05;

// 绝对坐标单点触控屏/Digitizer HID 描述符（坐标范围 0..32767）
static const uint8_t kAbsTouchReportDescriptor[] = {
  0x05, 0x0D,        // Usage Page (Digitizers)
  0x09, 0x04,        // Usage (Touch Screen)
  0xA1, 0x01,        // Collection (Application)
  0x85, REPORT_ID_ABS_TOUCH,
  0x09, 0x22,        //   Usage (Finger)
  0xA1, 0x02,        //   Collection (Logical)
  0x09, 0x42,        //     Usage (Tip Switch)
  0x15, 0x00,        //     Logical Minimum (0)
  0x25, 0x01,        //     Logical Maximum (1)
  0x75, 0x01,        //     Report Size (1)
  0x95, 0x01,        //     Report Count (1)
  0x81, 0x02,        //     Input (Data,Var,Abs)
  0x09, 0x32,        //     Usage (In Range)
  0x81, 0x02,        //     Input (Data,Var,Abs)
  0x75, 0x06,        //     Report Size (6) - Padding
  0x95, 0x01,        //     Report Count (1)
  0x81, 0x03,        //     Input (Const,Var,Abs)
  0x05, 0x01,        //     Usage Page (Generic Desktop)
  0x09, 0x30,        //     Usage (X)
  0x15, 0x00,        //     Logical Minimum (0)
  0x26, 0xFF, 0x7F,  //     Logical Maximum (32767)
  0x75, 0x10,        //     Report Size (16)
  0x95, 0x01,        //     Report Count (1)
  0x81, 0x02,        //     Input (Data,Var,Abs)
  0x09, 0x31,        //     Usage (Y)
  0x15, 0x00,        //     Logical Minimum (0)
  0x26, 0xFF, 0x7F,  //     Logical Maximum (32767)
  0x75, 0x10,        //     Report Size (16)
  0x95, 0x01,        //     Report Count (1)
  0x81, 0x02,        //     Input (Data,Var,Abs)
  0xC0,              //   End Collection
  0xC0               // End Collection
};

#pragma pack(push, 1)
struct AbsTouchReport {
  uint8_t flags; // bit0: tip switch (touching), bit1: in range
  uint16_t x;    // 0..32767
  uint16_t y;    // 0..32767
};
#pragma pack(pop)

class UsbAbsTouchDevice : public USBHIDDevice {
public:
  UsbAbsTouchDevice() {
    static bool initialized = false;
    if (!initialized) {
      initialized = true;
      hid_.addDevice(this, sizeof(kAbsTouchReportDescriptor));
    }
  }

  void begin() { hid_.begin(); }

  uint16_t _onGetDescriptor(uint8_t* buffer) override {
    memcpy(buffer, kAbsTouchReportDescriptor, sizeof(kAbsTouchReportDescriptor));
    return sizeof(kAbsTouchReportDescriptor);
  }

  bool send(uint16_t x, uint16_t y, bool pressed) {
    AbsTouchReport rpt;
    rpt.flags = pressed ? 0x03 : 0x02; // in-range + optional tip
    rpt.x = min<uint16_t>(x, 32767);
    rpt.y = min<uint16_t>(y, 32767);
    return hid_.SendReport(REPORT_ID_ABS_TOUCH, &rpt, sizeof(rpt));
  }

  void release(uint16_t x, uint16_t y) {
    AbsTouchReport rpt;
    rpt.flags = 0x00;
    rpt.x = min<uint16_t>(x, 32767);
    rpt.y = min<uint16_t>(y, 32767);
    hid_.SendReport(REPORT_ID_ABS_TOUCH, &rpt, sizeof(rpt));
  }

private:
  USBHID hid_;
};

class S3HidController {
public:
  bool absMode = true;       // 默认推荐绝对触控模式（Android 原生支持）
  int32_t curRelX = 0;       // 相对鼠标追踪坐标 (归一化 0..1000 估算)
  int32_t curRelY = 0;
  float relGainX = 1.0f;     // Android 鼠标加速补偿系数
  float relGainY = 1.0f;
  uint32_t actionCount = 0;

  void begin() {
    // 自定义 VID/PID（Espressif 测试 PID，与 App usb_device_filter.xml 对应）
    USB.VID(0x303A);
    USB.PID(0x8231);
    USB.productName("S3-Agent HID Bridge");
    USB.manufacturerName("S3Agent");
    USB.serialNumber("S3A-0001");

    mouse_.begin();
    keyboard_.begin();
    consumer_.begin();
    absTouch_.begin();
    USB.begin();
  }

  static uint16_t normToAbs(int32_t norm) {
    int32_t clamped = constrain(norm, 0, 1000);
    return static_cast<uint16_t>((clamped * 32767L) / 1000L);
  }

  // 分片相对移动，避免超过 int8_t (-127..127)
  void moveRelative(int32_t dx, int32_t dy) {
    while (dx != 0 || dy != 0) {
      int8_t sx = static_cast<int8_t>(constrain(dx, -127, 127));
      int8_t sy = static_cast<int8_t>(constrain(dy, -127, 127));
      mouse_.move(sx, sy, 0);
      dx -= sx;
      dy -= sy;
      delay(4);
    }
    actionCount++;
  }

  // 类似 esp32-iphone-agent：将相对光标强行顶到屏幕左上角归零
  void homeCursor() {
    for (int i = 0; i < 16; ++i) {
      mouse_.move(-127, -127, 0);
      delay(5);
    }
    curRelX = 0;
    curRelY = 0;
    actionCount++;
  }

  void wiggle() {
    moveRelative(18, 0);
    delay(45);
    moveRelative(-36, 0);
    delay(45);
    moveRelative(18, 0);
  }

  void clickAtCurrent(uint8_t button = MOUSE_LEFT) {
    mouse_.press(button);
    delay(45);
    mouse_.release(button);
    actionCount++;
  }

  void tap(int32_t normX, int32_t normY, bool useAbs, int32_t screenW = 1080, int32_t screenH = 2400) {
    normX = constrain(normX, 0, 1000);
    normY = constrain(normY, 0, 1000);

    if (useAbs) {
      uint16_t ax = normToAbs(normX);
      uint16_t ay = normToAbs(normY);
      absTouch_.send(ax, ay, true);
      delay(55);
      absTouch_.release(ax, ay);
    } else {
      // 相对归零定位点击（当目标设备不响应 Digitizer 时使用）
      homeCursor();
      delay(30);
      int32_t tx = static_cast<int32_t>((normX / 1000.0f) * (screenW * 0.5f) * relGainX);
      int32_t ty = static_cast<int32_t>((normY / 1000.0f) * (screenH * 0.5f) * relGainY);
      moveRelative(tx, ty);
      delay(35);
      clickAtCurrent(MOUSE_LEFT);
      curRelX = normX;
      curRelY = normY;
    }
    actionCount++;
  }

  void swipe(int32_t x1, int32_t y1, int32_t x2, int32_t y2, int32_t durationMs, bool useAbs,
             int32_t screenW = 1080, int32_t screenH = 2400) {
    durationMs = constrain(durationMs, 80, 3000);
    const int steps = max(8, durationMs / 16);
    const int stepDelay = max(8, durationMs / steps);

    if (useAbs) {
      uint16_t sx = normToAbs(x1);
      uint16_t sy = normToAbs(y1);
      absTouch_.send(sx, sy, true);
      delay(25);
      for (int i = 1; i <= steps; ++i) {
        float t = static_cast<float>(i) / steps;
        // Ease-in-out 平滑插值，模拟人手滑动惯性
        float ease = t < 0.5f ? 2.0f * t * t : 1.0f - pow(-2.0f * t + 2.0f, 2) / 2.0f;
        int32_t cx = x1 + static_cast<int32_t>((x2 - x1) * ease);
        int32_t cy = y1 + static_cast<int32_t>((y2 - y1) * ease);
        absTouch_.send(normToAbs(cx), normToAbs(cy), true);
        delay(stepDelay);
      }
      absTouch_.release(normToAbs(x2), normToAbs(y2));
    } else {
      homeCursor();
      delay(20);
      int32_t sx = static_cast<int32_t>((x1 / 1000.0f) * (screenW * 0.5f) * relGainX);
      int32_t sy = static_cast<int32_t>((y1 / 1000.0f) * (screenH * 0.5f) * relGainY);
      int32_t dx = static_cast<int32_t>(((x2 - x1) / 1000.0f) * (screenW * 0.5f) * relGainX);
      int32_t dy = static_cast<int32_t>(((y2 - y1) / 1000.0f) * (screenH * 0.5f) * relGainY);
      moveRelative(sx, sy);
      mouse_.press(MOUSE_LEFT);
      delay(25);
      for (int i = 1; i <= steps; ++i) {
        moveRelative(dx / steps, dy / steps);
        delay(stepDelay);
      }
      mouse_.release(MOUSE_LEFT);
      curRelX = x2;
      curRelY = y2;
    }
    actionCount++;
  }

  void typeText(const String& text) {
    for (size_t i = 0; i < text.length(); ++i) {
      char c = text[i];
      if (c == '\n') {
        keyboard_.write(KEY_RETURN);
      } else if (c == '\t') {
        keyboard_.write(KEY_TAB);
      } else if (static_cast<uint8_t>(c) >= 0x20 && static_cast<uint8_t>(c) <= 0x7E) {
        keyboard_.write(c);
      }
      delay(14);
    }
    actionCount++;
  }

  bool sendSpecialKey(const String& code) {
    String k = code;
    k.toUpperCase();
    if (k == "ENTER" || k == "RETURN") keyboard_.write(KEY_RETURN);
    else if (k == "BACKSPACE") keyboard_.write(KEY_BACKSPACE);
    else if (k == "TAB") keyboard_.write(KEY_TAB);
    else if (k == "ESC" || k == "ESCAPE") keyboard_.write(KEY_ESC);
    else if (k == "SPACE") keyboard_.write(' ');
    else if (k == "UP") keyboard_.write(KEY_UP_ARROW);
    else if (k == "DOWN") keyboard_.write(KEY_DOWN_ARROW);
    else if (k == "LEFT") keyboard_.write(KEY_LEFT_ARROW);
    else if (k == "RIGHT") keyboard_.write(KEY_RIGHT_ARROW);
    else if (k == "DELETE" || k == "DEL") keyboard_.write(KEY_DELETE);
    else if (k == "DEL_ALL") {
      keyboard_.press(KEY_LEFT_CTRL);
      keyboard_.press('a');
      delay(25);
      keyboard_.releaseAll();
      delay(20);
      keyboard_.write(KEY_BACKSPACE);
    } else {
      return false;
    }
    actionCount++;
    return true;
  }

  void pressHome() {
    consumer_.press(CONSUMER_CONTROL_HOME);
    delay(45);
    consumer_.release();
    actionCount++;
  }

  void pressBack() {
    consumer_.press(CONSUMER_CONTROL_BACK);
    delay(45);
    consumer_.release();
    actionCount++;
  }

  void openRecents() {
    keyboard_.press(KEY_LEFT_ALT);
    keyboard_.press(KEY_TAB);
    delay(60);
    keyboard_.releaseAll();
    actionCount++;
  }

  void pullNotifications() {
    swipe(500, 12, 500, 700, 320, absMode);
  }

  void resetAll() {
    mouse_.release(MOUSE_ALL);
    keyboard_.releaseAll();
    consumer_.release();
    absTouch_.release(0, 0);
  }

private:
  USBHIDMouse mouse_;
  USBHIDKeyboard keyboard_;
  USBHIDConsumerControl consumer_;
  UsbAbsTouchDevice absTouch_;
};
```

### 4.2 `hardware/hid_bridge/hid_protocol.h`

```cpp
#pragma once
#include <Arduino.h>

// 轻量 JSON 字段提取（避免在 MCU 端引入大型解析库开销）
namespace JsonMini {

inline String extractString(const String& json, const char* key, const String& fallback = "") {
  String pattern = String("\"") + key + "\"";
  int keyPos = json.indexOf(pattern);
  if (keyPos < 0) return fallback;
  int colon = json.indexOf(':', keyPos + pattern.length());
  if (colon < 0) return fallback;
  int q1 = json.indexOf('"', colon + 1);
  if (q1 < 0) return fallback;
  String out;
  bool escaped = false;
  for (int i = q1 + 1; i < json.length(); ++i) {
    char c = json[i];
    if (escaped) {
      if (c == 'n') out += '\n';
      else if (c == 't') out += '\t';
      else if (c == 'r') out += '\r';
      else out += c;
      escaped = false;
    } else if (c == '\\') {
      escaped = true;
    } else if (c == '"') {
      return out;
    } else {
      out += c;
    }
  }
  return fallback;
}

inline int32_t extractInt(const String& json, const char* key, int32_t fallback = 0) {
  String pattern = String("\"") + key + "\"";
  int keyPos = json.indexOf(pattern);
  if (keyPos < 0) return fallback;
  int colon = json.indexOf(':', keyPos + pattern.length());
  if (colon < 0) return fallback;
  int i = colon + 1;
  while (i < json.length() && (json[i] == ' ' || json[i] == '\t')) i++;
  int start = i;
  if (i < json.length() && json[i] == '-') i++;
  while (i < json.length() && isDigit(json[i])) i++;
  if (i == start) return fallback;
  return json.substring(start, i).toInt();
}

inline float extractFloat(const String& json, const char* key, float fallback = 1.0f) {
  String pattern = String("\"") + key + "\"";
  int keyPos = json.indexOf(pattern);
  if (keyPos < 0) return fallback;
  int colon = json.indexOf(':', keyPos + pattern.length());
  if (colon < 0) return fallback;
  int i = colon + 1;
  while (i < json.length() && (json[i] == ' ' || json[i] == '\t')) i++;
  int start = i;
  while (i < json.length() && (isDigit(json[i]) || json[i] == '.' || json[i] == '-')) i++;
  if (i == start) return fallback;
  return json.substring(start, i).toFloat();
}

} // namespace JsonMini
```

### 4.3 `hardware/hid_bridge/ble_bridge.h`（可选 NimBLE 双模控制）

```cpp
#pragma once
#include <Arduino.h>

#ifdef ENABLE_BLE_BRIDGE
#include <NimBLEDevice.h>

// 使用 Nordic UART Service (NUS) UUID，方便通用 BLE 调试工具与双机分离模式
static constexpr const char* NUS_SERVICE_UUID = "6E400001-B5A3-F393-E0A9-E50E24DCCA9E";
static constexpr const char* NUS_RX_CHAR_UUID = "6E400002-B5A3-F393-E0A9-E50E24DCCA9E";
static constexpr const char* NUS_TX_CHAR_UUID = "6E400003-B5A3-F393-E0A9-E50E24DCCA9E";

typedef void (*BleCommandCallback)(const String& line);

class S3BleBridge : public NimBLEServerCallbacks, public NimBLECharacteristicCallbacks {
public:
  bool connected = false;

  void begin(const char* name, BleCommandCallback cb) {
    cb_ = cb;
    NimBLEDevice::init(name);
    NimBLEDevice::setPower(ESP_PWR_LVL_P6);
    NimBLEServer* server = NimBLEDevice::createServer();
    server->setCallbacks(this);

    NimBLEService* svc = server->createService(NUS_SERVICE_UUID);
    txChar_ = svc->createCharacteristic(NUS_TX_CHAR_UUID, NIMBLE_PROPERTY::NOTIFY);
    NimBLECharacteristic* rxChar = svc->createCharacteristic(
      NUS_RX_CHAR_UUID, NIMBLE_PROPERTY::WRITE | NIMBLE_PROPERTY::WRITE_NR
    );
    rxChar->setCallbacks(this);
    svc->start();

    NimBLEAdvertising* adv = NimBLEDevice::getAdvertising();
    adv->addServiceUUID(NUS_SERVICE_UUID);
    adv->setScanResponse(true);
    adv->start();
  }

  void notifyLine(const String& line) {
    if (connected && txChar_ != nullptr) {
      String payload = line + "\n";
      txChar_->setValue(reinterpret_cast<const uint8_t*>(payload.c_str()), payload.length());
      txChar_->notify();
    }
  }

  void onConnect(NimBLEServer*) override { connected = true; }
  void onDisconnect(NimBLEServer*) override {
    connected = false;
    NimBLEDevice::startAdvertising();
  }

  void onWrite(NimBLECharacteristic* c) override {
    std::string val = c->getValue();
    if (!val.empty() && cb_ != nullptr) {
      String line = String(val.c_str());
      line.trim();
      if (line.length() > 0) cb_(line);
    }
  }

private:
  NimBLECharacteristic* txChar_ = nullptr;
  BleCommandCallback cb_ = nullptr;
};
#endif
```

### 4.4 `hardware/hid_bridge/hid_bridge.ino`

```cpp
// 智控 S3 (ESP32-S3 USB-C HID + CDC 控制桥固件)
// 兼容参考: https://github.com/onehumanbeing/esp32-iphone-agent
// 如需开启 BLE 控制通道，请取消下面注释并安装 NimBLE-Arduino >= 1.4.2
// #define ENABLE_BLE_BRIDGE

#include "USB.h"
#include "USBCDC.h"
#include "usb_hid_controller.h"
#include "hid_protocol.h"
#include "ble_bridge.h"

static constexpr const char* FW_VERSION = "s3-agent-1.0.0";
static constexpr uint32_t MAX_LINE_LEN = 1024;

// USB CDC 控制通道（与 HID 共用一根 Type-C 线）
USBCDC USBSerial;
S3HidController hid;

#ifdef ENABLE_BLE_BRIDGE
S3BleBridge ble;
#endif

static String lineBuf;

void reply(const String& json, bool fromBle = false) {
  USBSerial.println(json);
#ifdef ENABLE_BLE_BRIDGE
  if (fromBle) ble.notifyLine(json);
#else
  (void)fromBle;
#endif
}

String makeOk(const String& cmd, const String& extra = "") {
  String out = "{\"ok\":true,\"cmd\":\"" + cmd + "\"";
  if (extra.length() > 0) out += "," + extra;
  out += ",\"ts\":" + String(millis()) + "}";
  return out;
}

String makeErr(const String& cmd, const String& err) {
  return "{\"ok\":false,\"cmd\":\"" + cmd + "\",\"err\":\"" + err + "\",\"ts\":" + String(millis()) + "}";
}

void handleCommand(const String& rawLine, bool fromBle = false) {
  String line = rawLine;
  line.trim();
  if (line.length() == 0) return;

  String cmd;
  if (line.startsWith("{")) {
    cmd = JsonMini::extractString(line, "cmd");
  } else {
    // 兼容极简串口文本指令，如: PING / HOME / BACK / WIGGLE
    int sp = line.indexOf(' ');
    cmd = (sp > 0) ? line.substring(0, sp) : line;
  }
  cmd.toLowerCase();

  if (cmd == "ping" || cmd == "status") {
    bool bleOn = false;
#ifdef ENABLE_BLE_BRIDGE
    bleOn = ble.connected;
#endif
    String extra = "\"fw\":\"" + String(FW_VERSION) + "\""
                   ",\"usb\":true"
                   ",\"ble\":" + String(bleOn ? "true" : "false") +
                   ",\"mode\":\"" + String(hid.absMode ? "abs" : "rel") + "\""
                   ",\"tx\":" + String(hid.actionCount) +
                   ",\"gainX\":" + String(hid.relGainX, 2) +
                   ",\"gainY\":" + String(hid.relGainY, 2);
    reply(makeOk(cmd, extra), fromBle);
  } else if (cmd == "mode") {
    String val = JsonMini::extractString(line, "value", "abs");
    val.toLowerCase();
    hid.absMode = (val != "rel");
    reply(makeOk(cmd, "\"mode\":\"" + String(hid.absMode ? "abs" : "rel") + "\""), fromBle);
  } else if (cmd == "calib") {
    hid.relGainX = constrain(JsonMini::extractFloat(line, "gainX", hid.relGainX), 0.2f, 4.0f);
    hid.relGainY = constrain(JsonMini::extractFloat(line, "gainY", hid.relGainY), 0.2f, 4.0f);
    reply(makeOk(cmd, "\"gainX\":" + String(hid.relGainX, 2) + ",\"gainY\":" + String(hid.relGainY, 2)), fromBle);
  } else if (cmd == "home_cursor") {
    hid.homeCursor();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "wiggle") {
    hid.wiggle();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "move") {
    int32_t dx = JsonMini::extractInt(line, "dx", 0);
    int32_t dy = JsonMini::extractInt(line, "dy", 0);
    hid.moveRelative(dx, dy);
    reply(makeOk(cmd, "\"dx\":" + String(dx) + ",\"dy\":" + String(dy)), fromBle);
  } else if (cmd == "click") {
    uint8_t btn = static_cast<uint8_t>(JsonMini::extractInt(line, "button", MOUSE_LEFT));
    hid.clickAtCurrent(btn);
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "tap") {
    int32_t x = JsonMini::extractInt(line, "x", 500);
    int32_t y = JsonMini::extractInt(line, "y", 500);
    int32_t w = JsonMini::extractInt(line, "w", 1080);
    int32_t h = JsonMini::extractInt(line, "h", 2400);
    String modeStr = JsonMini::extractString(line, "mode", hid.absMode ? "abs" : "rel");
    bool useAbs = (modeStr != "rel");
    hid.tap(x, y, useAbs, w, h);
    reply(makeOk(cmd, "\"x\":" + String(x) + ",\"y\":" + String(y)), fromBle);
  } else if (cmd == "swipe") {
    int32_t x1 = JsonMini::extractInt(line, "x1", 500);
    int32_t y1 = JsonMini::extractInt(line, "y1", 800);
    int32_t x2 = JsonMini::extractInt(line, "x2", 500);
    int32_t y2 = JsonMini::extractInt(line, "y2", 250);
    int32_t ms = JsonMini::extractInt(line, "ms", 360);
    int32_t w = JsonMini::extractInt(line, "w", 1080);
    int32_t h = JsonMini::extractInt(line, "h", 2400);
    String modeStr = JsonMini::extractString(line, "mode", hid.absMode ? "abs" : "rel");
    bool useAbs = (modeStr != "rel");
    hid.swipe(x1, y1, x2, y2, ms, useAbs, w, h);
    reply(makeOk(cmd, "\"ms\":" + String(ms)), fromBle);
  } else if (cmd == "type") {
    String text = JsonMini::extractString(line, "text", "");
    if (text.length() == 0) {
      reply(makeErr(cmd, "empty_text"), fromBle);
    } else {
      hid.typeText(text);
      reply(makeOk(cmd, "\"len\":" + String(text.length())), fromBle);
    }
  } else if (cmd == "key") {
    String code = JsonMini::extractString(line, "code", "");
    if (hid.sendSpecialKey(code)) reply(makeOk(cmd, "\"code\":\"" + code + "\""), fromBle);
    else reply(makeErr(cmd, "unknown_key"), fromBle);
  } else if (cmd == "home") {
    hid.pressHome();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "back") {
    hid.pressBack();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "recents") {
    hid.openRecents();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "notify") {
    hid.pullNotifications();
    reply(makeOk(cmd), fromBle);
  } else if (cmd == "reset") {
    hid.resetAll();
    reply(makeOk(cmd), fromBle);
  } else {
    reply(makeErr(cmd, "unknown_cmd"), fromBle);
  }
}

#ifdef ENABLE_BLE_BRIDGE
void onBleLine(const String& line) {
  handleCommand(line, true);
}
#endif

void setup() {
  USBSerial.begin(115200);
  hid.begin();
#ifdef ENABLE_BLE_BRIDGE
  ble.begin("S3-Agent-Bridge", onBleLine);
#endif
  delay(800);
  reply("{\"ok\":true,\"event\":\"boot\",\"fw\":\"" + String(FW_VERSION) + "\"}");
}

void loop() {
  while (USBSerial.available() > 0) {
    char c = static_cast<char>(USBSerial.read());
    if (c == '\r') continue;
    if (c == '\n') {
      if (lineBuf.length() > 0) {
        handleCommand(lineBuf, false);
        lineBuf = "";
      }
    } else if (lineBuf.length() < MAX_LINE_LEN) {
      lineBuf += c;
    } else {
      lineBuf = "";
      reply(makeErr("rx", "line_overflow"));
    }
  }
  delay(1);
}
```

---

## 五、PlatformIO 配置（可选替代方案）

```ini
; hardware/platformio.ini
[env:esp32s3]
platform = espressif32
board = esp32-s3-devkitc-1
framework = arduino
monitor_speed = 115200
build_flags =
  -DARDUINO_USB_MODE=0          ; 0 = TinyUSB (支持复合 HID + CDC)
  -DARDUINO_USB_CDC_ON_BOOT=1   ; 启动时启用 USB CDC
  -DBOARD_HAS_PSRAM
  ; -DENABLE_BLE_BRIDGE         ; 取消注释以开启 BLE 双模
lib_deps =
  ; h2zero/NimBLE-Arduino @ ^1.4.2  ; 开启 BLE 时启用
```

---

## 六、编译脚本 (`hardware/build.sh`)

> 依赖安装：先安装 `arduino-cli`（macOS: `brew install arduino-cli` / Linux: 官方安装脚本）。

```bash
#!/usr/bin/env bash
set -euo pipefail

# 用法: ./hardware/build.sh [xiao|devkitc] [with-ble]
BOARD_PRESET="${1:-xiao}"
BLE_FLAG="${2:-}"
SKETCH_DIR="$(cd "$(dirname "$0")/hid_bridge" && pwd)"
BUILD_DIR="$(cd "$(dirname "$0")" && pwd)/.build"

# 检查 arduino-cli
if ! command -v arduino-cli >/dev/null 2>&1; then
  echo "❌ 未检测到 arduino-cli，请先安装: https://arduino.github.io/arduino-cli/"
  exit 1
fi

# 更新索引并安装 Espressif ESP32 Core (3.x 含 TinyUSB 完整支持)
echo "📦 检查 ESP32 工具链..."
arduino-cli config init --overwrite >/dev/null 2>&1 || true
arduino-cli config add board_manager.additional_urls https://espressif.github.io/arduino-esp32/package_esp32_index.json >/dev/null 2>&1 || true
arduino-cli core update-index
arduino-cli core install esp32:esp32

if [[ "$BLE_FLAG" == "with-ble" ]]; then
  echo "📦 安装 NimBLE-Arduino..."
  arduino-cli lib install "NimBLE-Arduino"
  EXTRA_FLAGS="--build-property compiler.cpp.extra_flags=-DENABLE_BLE_BRIDGE"
else
  EXTRA_FLAGS=""
fi

case "$BOARD_PRESET" in
  xiao)
    # Seeed Studio XIAO ESP32-S3 (8MB Flash, OPI PSRAM, TinyUSB Composite)
    FQBN="esp32:esp32:XIAO_ESP32S3:USBMode=default,CDCOnBoot=cdc,UploadMode=default,PSRAM=opi,PartitionScheme=huge_app"
    ;;
  devkitc)
    # ESP32-S3-DevKitC-1 N16R8
    FQBN="esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=cdc,UploadMode=default,FlashSize=16M,PSRAM=opi,PartitionScheme=app3M_fat9M_16MB"
    ;;
  *)
    echo "❌ 不支持的板型: $BOARD_PRESET (可选: xiao | devkitc)"
    exit 1
    ;;
esac

echo "🔨 编译固件 ($BOARD_PRESET)..."
mkdir -p "$BUILD_DIR"
arduino-cli compile \
  --fqbn "$FQBN" \
  --output-dir "$BUILD_DIR" \
  $EXTRA_FLAGS \
  "$SKETCH_DIR"

echo "✅ 编译完成！产物位于: $BUILD_DIR"
ls -lh "$BUILD_DIR"/*.bin
```

---

## 七、一键烧录脚本 (`hardware/flash.sh`)

```bash
#!/usr/bin/env bash
set -euo pipefail

# 用法: ./hardware/flash.sh [xiao|devkitc] [/dev/ttyACM0] [with-ble]
BOARD_PRESET="${1:-xiao}"
PORT="${2:-}"
BLE_FLAG="${3:-}"
DIR="$(cd "$(dirname "$0")" && pwd)"
SKETCH_DIR="$DIR/hid_bridge"
BUILD_DIR="$DIR/.build"

# 1. 自动编译（若尚未生成产物）
if [[ ! -f "$BUILD_DIR/hid_bridge.ino.bin" ]]; then
  "$DIR/build.sh" "$BOARD_PRESET" "$BLE_FLAG"
fi

# 2. 自动探测串口
if [[ -z "$PORT" ]]; then
  echo "🔍 自动探测 ESP32-S3 串口..."
  PORT=$(ls /dev/cu.usbmodem* /dev/cu.usbserial* /dev/ttyACM* /dev/ttyUSB* 2>/dev/null | head -n 1 || true)
fi

if [[ -z "$PORT" ]]; then
  echo "❌ 未检测到串口设备！"
  echo "   请按住板载 BOOT 键不放，再短按 RESET 键进入 ROM 下载模式后重试。"
  exit 1
fi

case "$BOARD_PRESET" in
  xiao)
    FQBN="esp32:esp32:XIAO_ESP32S3:USBMode=default,CDCOnBoot=cdc,UploadMode=default,PSRAM=opi,PartitionScheme=huge_app"
    ;;
  devkitc)
    FQBN="esp32:esp32:esp32s3:USBMode=default,CDCOnBoot=cdc,UploadMode=default,FlashSize=16M,PSRAM=opi,PartitionScheme=app3M_fat9M_16MB"
    ;;
  *)
    echo "❌ 不支持的板型: $BOARD_PRESET"
    exit 1
    ;;
esac

echo "⚡ 开始烧录至 $PORT ($BOARD_PRESET)..."
arduino-cli upload \
  --fqbn "$FQBN" \
  --port "$PORT" \
  --input-dir "$BUILD_DIR" \
  "$SKETCH_DIR"

echo "✅ 烧录成功！可用以下命令查看启动报文："
echo "   arduino-cli monitor -p $PORT -c baudrate=115200"
echo "   发送 {\"cmd\":\"ping\"} 后将返回 {\"ok\":true,\"cmd\":\"ping\",\"fw\":\"s3-agent-1.0.0\",...}"
```

### 7.1 Linux 串口权限快速配置（如报 `Permission denied`）

```bash
sudo usermod -aG dialout $USER
# 重新登录后生效，或临时执行:
sudo chmod 666 /dev/ttyACM0
```

---

## 八、本地大模型部署速查（Brain 端）

| 后端 | 推荐启动命令 | App 中 Base URL 示例 | 推荐视觉模型 |
| :--- | :--- | :--- | :--- |
| **Ollama** | `OLLAMA_HOST=0.0.0.0:11434 ollama serve` | `http://192.168.1.100:11434/v1` | `qwen2.5vl:7b` / `gemma3:12b` |
| **LM Studio** | 开启 Local Server 并勾选 CORS/LAN | `http://192.168.1.100:1234/v1` | `qwen2.5-vl-7b-instruct` |
| **vLLM** | `vllm serve Qwen/Qwen2.5-VL-7B-Instruct --host 0.0.0.0 --port 8000` | `http://192.168.1.100:8000/v1` | `Qwen/Qwen2.5-VL-7B-Instruct` |
| **llama.cpp** | `./llama-server -m model.gguf --mmproj mmproj.gguf --host 0.0.0.0 --port 8080` | `http://192.168.1.100:8080/v1` | 本地 GGUF 视觉模型 |

---

## 九、常见问题排查

1. **Android 插入 ESP32-S3 后 App 扫描不到设备**
   - 确认使用的是 **支持数据传输的 Type-C 线**（非纯充电线）。
   - DevKitC-1 必须插在丝印为 **`USB`**（非 `UART`）的口上。
   - 部分手机需在「设置 -> 其他设置 -> OTG 连接」中手动打开 OTG 开关。
2. **相对鼠标模式点击位置偏移**
   - 优先切换为 **绝对触控模式 (`abs`)**（Android 10+ 原生识别 Digitizer 绝对坐标，无需归零校准）。
   - 若必须使用相对鼠标模式：在 Android「设置 -> 系统 -> 指针速度」将加速度调到最低，并在 App「硬件桥」页执行 `归零校准` 与调节 X/Y 增益系数。
3. **USB HID 键盘不支持直接输入中文**
   - 标准 USB HID 键盘扫描码只对应 ASCII/英文字键位；若任务包含中文输入，建议让本地 VLM 在系统剪贴板/输入法拼音候选状态下操作，或配合 App 中转输入方案。
4. **烧录失败（Waiting for download）**
   - `USBMode=default` (TinyUSB) 刷入后，若端口未响应软复位，请按住 `BOOT` 键 -> 按一下 `RESET` -> 松开 `BOOT`，再执行 `./hardware/flash.sh`。
5. **本地 VLM 返回无法解析的文本**
   - 确保选用 **支持视觉输入的 VLM 模型**（纯文本模型无法理解屏幕截图），且 App「模型」页的 Base URL 末尾为 `/v1`（App 会自动拼接 `/models` 与 `/chat/completions`）。
