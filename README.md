# Clash Pulse

基于 [Clash Meta for Android](https://github.com/MetaCubeX/ClashMetaForAndroid) 和 [Mihomo](https://github.com/MetaCubeX/mihomo) 的独立 Android 客户端分支。本项目由社区维护，和上游项目分别发布。

[下载稳定版](https://github.com/DianaQWQ/Clash-Pulse/releases/latest) · [发布记录](https://github.com/DianaQWQ/Clash-Pulse/releases)

## 安装和升级

一般的 64 位 Android 手机选 arm64-v8a。架构不确定时选 universal。首次使用请导入自己的合法配置，选中配置后点击首页状态卡启动。安装更新可能中断 VPN，建议先备份重要配置。请勿把订阅、节点凭据或含敏感信息的日志提交到公开仓库。

2.6.0 沿用本分支早期 Claude Check 的包名 com.github.metacubex.clash.claudecheck.meta 和发布证书。旧版的版本名称为 2.11.37-claudecheck.2.Meta。Android 依据递增的 versionCode 识别升级，本版为 211044。签名不一致的其他版本无法直接覆盖。
发布证书 SHA-256 为 c98cba4685f73ad9ba650e86f8889f0c0fa1174caaaf6fb3bebde5bc8b5314c6。

## 首页

* 通过首页右上角菜单选择策略组，点按当前节点切换。只有手动选择组支持切换节点。切换后会回读内核，确认实际选择。节点可用性仍需单独探测。
* 实时网速显示最近 60 秒的内核上传和下载统计，首页暂停时清空。策略组内的历史测速与实时 HTTPS 耗时分开显示。
* 首页连接后默认约每 10 秒向 www.gstatic.com/generate_204 发送一次 HTTPS 请求，超时为 6 秒。点按网络质量卡片查看详情，采样间隔调整为约 5 秒，关闭详情后恢复。两处共用最近 12 次样本。可在详情中将首页间隔改为 10、15、30 或 60 秒。连续失败 3 次起逐步延长间隔，最长 120 秒，成功后恢复。直连模式或没有策略组时使用 DIRECT。离开首页后停止安排新请求。
* 点按“网站测试”展开或收起结果，“全部测试”会检测 8 个站点，单批最多并发 4 个请求。点按结果查看 HTTP 状态、策略连接及 TLS 握手耗时。代理可能在远端解析域名，策略连接不是独立 TCP 或 DNS 耗时。数值表示收到 HTTPS 响应的耗时，不能保证实际登录或使用体验。
* 详情中的 P50 和 P95 按最近 12 次中成功请求的耗时排序，取向上取整的对应秩。样本较小时 P95 可能等于最大值。满 12 次后分别显示前后 6 次的平均成功耗时和成功数。检测到策略组当前选择或网络类型改变时清空统计窗口。负载均衡组可能没有固定当前节点，统计反映组的表现。
* “近期采样与网络变化”最多保留 60 条本页内存记录，可手动清空。网络类型来自采样时的系统信息，无法识别时显示 VPN 或未知网络。不会持续监控网络切换。
* 延迟从开始请求计至获得 204 响应头，包含连接和 TLS 时间。抖动曲线显示相邻成功样本耗时差的绝对值，摘要取均值。失败率是窗口内请求失败的占比，曲线按当前窗口逐点累计。失败可能来自目标站不可达、返回码错误或超时，不能直接解释为丢包。
* 检测出口需确认，向 ipwho.is 查询此策略本次请求的 IP、国家、地区、ISP 和 ASN。位置是第三方估算，自动策略可能改变路由。无法确认其他应用或所有连接的出口。
* 应用连接检查需要 Android 10 及以上、启用 VPN 并关闭系统代理。选择最多 8 个已安装的应用，点击开始后在 90 秒内分别发起新请求，返回查看代理、直连、拦截、失败、未知计数及最近 12 条详情。可按应用名和包名搜索。单选时会尝试自动打开应用。旧连接、绕过 VPN 的流量、共享 UID 和不可归属的连接无法独立核对。
* 智能网络诊断检查运行状态、内核 DNS、策略组基准和目标站响应。可选 Claude、ChatGPT、Gemini、GitHub 和 Google 基准站。选择目标后点击开始诊断，核对建议和下方的应用规则记录。主动测试走所选策略，规则记录来自应用连接检查的实际新连接。不同时间的两者可能使用不同节点。HTTP 返回不能确认账号或模型可用。

## 更新与隐私

设置 → 软件更新。默认在启动首页时检查稳定版，成功后间隔 24 小时。连续失败时分别等待 15 分钟、1 小时、6 小时，满足间隔后在下一次启动首页时检查。可关闭，亦可随时手动检查。客户端从本仓库最新稳定 Release 获取 pulse.json，用已安装应用的证书验证 SHA256withRSA 签名，按系统架构选包，必要时回退到 universal。用户确认后才下载，校验大小、SHA-256、包名、版本号及签名，再交给 Android 安装器。首次可能需要允许此来源安装。GitHub 不可达时可稍后重试。

上述探测和更新会向相应服务暴露请求来源 IP。更新检查不上传订阅、应用清单或节点配置。网络服务、规则和订阅提供商也可能根据用户配置收到请求。请参阅 [隐私说明](PRIVACY_POLICY.md)。

## 构建

JDK 21、Android SDK 35、NDK 29.0.14206865、CMake、Go 和 Git。使用带子模块的完整克隆。GitHub 自动生成的源码压缩包不含 Mihomo 子模块。

```sh
git clone --recurse-submodules https://github.com/DianaQWQ/Clash-Pulse.git
cd Clash-Pulse
./gradlew :app:assembleMetaRelease
```

Gradle 会在本地子模块应用 core/claude-route-mihomo.patch，并下载规则资产。若已有四份规则资产，可加 -x downloadGeoFiles。测试可在 core/src/main/golang 目录执行 go test ./native/routeaudit ./native/tunnel。原始上游基线为 MetaCubeX/ClashMetaForAndroid f454fa8，内核固定在 0455d0d28c4526937380505153e65a843d8612e8。

自行构建请使用自己的签名，更新仓库地址也应改为自己的发布渠道。发布者通过 PULSE_SIGNING 指定仓库外的签名配置文件，包含 keystore.file、keystore.password、key.alias 和 key.password。密钥文件路径相对于该配置文件。未配置时构建会使用调试签名，无法升级官方发布包。

发布前同步递增 versionCode 与版本名称，将五个签名 APK 按 Clash-Pulse-版本-架构.apk 命名放在同一目录。使用 JDK 21 在本地生成更新清单，参数应与本次 APK 一致。

```sh
java tools/SignRelease.java dist 2.6.0 211044 notes.txt
```

校验后将五个 APK 与 pulse.json 一并发布到 v版本 的稳定 Release。请勿公开密钥、签名配置或本地构建缓存。

## 许可

遵循 [GNU GPL v3](LICENSE)。保留上游作品的版权与[第三方许可](NOTICE)。本分支改动包括 Android 首页、网络测量、节点选择反馈、应用路由检查和更新机制。

## 本地回归测试

使用 Kotlin 2.1 编译器和 JDK 17。策略测试不需要 Android 设备。

    kotlinc app/src/main/java/com/github/kr328/clash/PulsePolicy.kt tools/PulsePolicyTest.kt -include-runtime -d pulse-policy-tests.jar
    java -jar pulse-policy-tests.jar

初始化仓库锁定的 Mihomo 子模块后，在项目根目录执行以下命令测试内核。

    cd core/src/main/golang
    go test -run 'TestPulse|TestPhases' ./native/tunnel
