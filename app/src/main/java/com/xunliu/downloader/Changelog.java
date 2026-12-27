package com.xunliu.downloader;

/** 每个版本改了什么、修了什么，设置里「本版更新内容」直接读这里。 */
public final class Changelog {

    private Changelog() {
    }

    /** 从新到旧排。 */
    public static final String[] ENTRIES = new String[]{
"v2.18.4（本版）\n"
                    + "· 玻璃卡内的行分割线补齐：关注、消息两个列表的一整张卡里，行与行之间加 1dp #E4ECF2 细线\n"
                    + "  （对齐预览稿 .ac+.ac 的 border-top），不再是靠留白区分。\n"
                    + "· 所有底部浮起的玻璃抽屉（搜索、仓库详情、论坛、菜单、资料、设置）圆角统一 26→28dp。\n"
                    + "· 关注/消息列表开启 clipToPadding=false，滚到到底时列表不会被容器内边距裁掉一段。\n",

"v2.18.3\n"
                    + "· 首页严格按目标稿第 1 屏收口：搜索行改成「胶囊输入框 + 64dp 蓝色胶囊搜索按钮」；\n"
                    + "  「换一批」从下方小行移到「随机推荐」标题行的右侧（和预览稿一致）。\n"
                    + "· 首页去掉与目标稿冲突的干扰项：顶部版本 chip 隐藏（版本号已在副标题里）、\n"
                    + "  机器人/下载任务两个小胶囊隐藏（下载任务收进「快捷入口」卡）、常用玩机 chips 整行隐藏。\n"
                    + "· 主按钮蓝色常量从旧 #4EA8FF 校正为 #3B7BF6。\n",

"v2.18.2\n"
                    + "· 全站主色收口到目标稿的 #3B7BF6 系：以前散落在 22 个页面里的 #7CD3FF→#2C9AF0\n"
                    + "  青蓝渐变按钮全部换成 #5B93F8→#3B7BF6 的蓝，和预览稿 .pill / .bp 一致。\n"
                    + "· 搜索弹层的输入框改成 999dp 全圆角胶囊（对齐预览稿 .sbox 46dp 胶囊）。\n",

"v2.18.1\n"
                    + "· 严格对齐 22 屏目标稿：首页改成「顶栏（迅流下载 + 刷新圆钮）→ 大标题『商店就绪』33sp →\n"
                    + "  两行副信息（已关注 N · 可更新 M / 版本 vX (vc)）→ 蓝色胶囊『检查更新』→ 搜索行 → chips」。\n"
                    + "· 首页新增『快捷入口』小标题 + 一张玻璃卡内的 4 个图标（下载任务 / 关注更新 / 上传源码 / 日志诊断）。\n"
                    + "· 随机推荐改成目标稿的「单张玻璃卡 + 卡内多行」：列表自己带 #BDFFFFFF 玻璃底与 24dp 圆角，\n"
                    + "  行本身透明、靠留白与 1dp 分割线分开，不再一行一张卡；去掉首页大插画位，首屏直接给列表。\n"
                    + "· 关注页 / 消息页同样改成「一整张玻璃卡包含所有行」，行内不再各自带卡片背景。\n"
                    + "· 底部导航胶囊高度 68→62dp，选中项 #E4E7EC 圆角 24dp；右侧独立 54dp 圆形搜索钮保持。\n"
                    + "· 下载任务空态圆形图标 96→120dp，按钮改胶囊主按钮『去商店逛逛』。\n"
                    + "· 玻璃卡统一 #BDFFFFFF（≈74% 白）+ 1dp rgba(255,255,255,.68) 高光边，与预览稿一致。\n",

"v2.18.0\n"
                    + "· 视觉换成 HyperGO 轻玻璃极光：底色 #BFE4FF→#C6F3E6→#F7F9FC 静态渐变 + 两块淡光斑；\n"
                    + "  卡片 #CCFFFFFF 半透明白、24dp 圆角、1dp #66FFFFFF 高光边，只用一层 Drawable（不叠 LayerDrawable）。\n"
                    + "· 文字层级按目标稿：大状态 33sp #1B2B38 / 页标题 25sp #142634 / 卡片标题 15sp #111827 /\n"
                    + "  副标题 12.5sp #667085 / 右侧值 #8A94A6 / 分组小标题 12sp #7B8794（在卡片外）。\n"
                    + "· 主色 #3B7BF6，成功 #16803C，危险 #DC2626；主按钮胶囊白字，次按钮半透明白底无描边；\n"
                    + "  开关：开 #3B7BF6、关 #D8DEE9（轨道和滑块同一状态色）。\n"
                    + "· 底部导航改悬浮胶囊：#E8FFFFFF / 32dp 圆角 / 62dp 高 / 左右 16dp / 底 14dp；\n"
                    + "  选中项 #E4E7EC 圆角 24dp；右侧新增 54dp 圆形搜索按钮（点开搜索弹层）。\n"
                    + "· 首页：标题改「商店就绪」33sp，副信息实时显示「已关注 N · 可更新 M · vX.Y.Z」；\n"
                    + "  分类 chips 下新增 4 个快捷入口（下载任务 / 关注更新 / 上传源码 / 日志诊断）；\n"
                    + "  「随机推荐」标题改分组小字，#EAF2F8 浅色骨架，换一批仍是旧数据留到新数据到齐再 DiffUtil 替换。\n"
                    + "· 下载任务空态改成玻璃圆形下载图标 + 「去商店逛逛」主按钮，不再用大插画。\n"
                    + "· 关注 / 消息 / GitHub / 作者 / 设置 / 仓库详情统一走玻璃卡（24dp），设置行高 56-64dp、细线 #E4ECF2。\n"
                    + "· 自更新保持「启动/重进/切前台必查」：60 秒防重入、默认不勾忽略、勾了才写 skip_vc、\n"
                    + "  更高 versionCode 自动恢复提醒；日志 update.auto.check / update.popup.show / update.popup.ignore 不变。\n",

"v2.17.0\n"
                    + "· 全站换成 Aurora Clean：页面底 #F5F9FF、纯白卡片 + 14dp 圆角 + 1dp #E8F0F9 细边，\n"
                    + "  去掉「每个元素都是大胶囊 + 粗描边 + 半透明玻璃」的堆砌感。\n"
                    + "· 设计令牌收口：主色 #2F7CF6 / 按下 #1D5FE0 / 成功 #16A34A / 警告 #F59E0B / 危险 #EF4444；\n"
                    + "  文字 #0F172A / #64748B / #94A3B8；分割线 #EEF3F9；骨架 #EAF2F8。\n"
                    + "· 按钮分两层：主按钮实心蓝 12dp 白字，次按钮 #EAF2FF 底蓝字无描边；\n"
                    + "  渐变按钮去掉白色流光与玻璃边，只留一层渐变（少一次逐像素混合）。\n"
                    + "· 底部导航：选中项浅蓝圆角底 + 蓝图标文字，未选中灰；导航条本身改成白卡 + 轻阴影。\n"
                    + "· 首页：横幅 124→104dp、标题 30sp 居中→21sp 左对齐、版本标签缩小贴左；\n"
                    + "  搜索框/按钮压到 44-48dp，上传入口从首页主位移出（GitHub 页里保留「上传源码」）；\n"
                    + "  推荐卡片压扁：图标 44dp、标题 14.5sp、描述最多 2 行、右侧小「获取」标签。\n"
                    + "· 关注页：48dp 圆头像 + 标题粗体 + 第二行「本机 vX · 最新 vY」+ 右侧小徽标「可更新」，\n"
                    + "  可更新项左侧加 3dp 绿条；状态不再用长绿胶囊。\n"
                    + "· 消息 / 作者动态卡片：白卡 14dp、内边距 12dp；作者主页统计改一行小数字块。\n"
                    + "· GitHub 页：账号区更紧凑，主位只留「上传源码 / 刷新」，新建仓库、编辑资料、复制链接、\n"
                    + "  权限自检、LSP 模块、退出登录全部收进「更多」。\n"
                    + "· 设置页：分组卡改纯白 + 细分割线，行高 56-64dp，右侧开关统一极光蓝，跳转项显示当前值。\n"
                    + "· 骨架屏配色跟着令牌走（#EAF2F8），换一批仍保留旧数据到新数据返回再平滑替换。\n",

"v2.16.11\n"
                    + "· 自更新弹窗改成「真能叫醒你」：启动、重进、切回前台各查一次（60 秒冷却，原来 12 小时节流会直接吞掉），\n"
                    + "  只有勾选「忽略本次更新（此版本不再提醒）」才不再弹；出现更高 versionCode 自动恢复提醒。\n"
                    + "· 弹窗加勾选框，按钮改为「立即更新 / 稍后」+ 小号「去 GitHub 查看」；日志新增 update.auto.check /\n"
                    + "  update.popup.show / update.popup.ignore，方便自证「到底弹没弹、为什么没弹」。\n"
                    + "· JSON 空值统一清洗：GitHub 昵称 / 简介 / 地点 / 仓库描述不再显示字面量 null，空描述显示「无描述」。\n"
                    + "· 版本号规范化：vv3.3.2 这类重复 v 修掉，vbeta 不再被硬加 v；纯数字长号显示成「构建 1000004」。\n"
                    + "· 「每 0 分钟」修掉：间隔文案改由 Fmt.everyGap 统一算（不足 1 分钟说秒，分钟向上取整）。\n"
                    + "· 可更新胶囊只写「可更新」，版本变化写在第二行「本机 vX → vY」（最多两行，超出省略）。\n"
                    + "· GitHub 页顶部仓库数改成跟列表实际条数一致（原来用 public_repos，出现「2 个」却列 3 个）。\n"
                    + "· 自带仓库补上包名映射：关注 / 消息里本软件不再显示「本机未安装」。\n"
                    + "· 消息正文清 HTML：<img>/<a> 等标签不再裸露，图片写成「[图片]」。\n"
                    + "· 首页顶部压缩：时钟 30sp→22sp、时间卡上下留白 14dp→8dp，推荐列表更容易进首屏。\n"
                    + "· 设置里的开关统一极光蓝，不再跟系统绿色混搭；上传页步骤编号连续（⑤/⑥ 不再重复成「·」）。\n",

"v2.16.10\n"
                    + "· 设置页重构：从「一堆平铺大胶囊」改成标准分组列表（6 组，组标题 + 一张卡 + 行间细分割线）。\n"
                    + "· 主页面只留高频开关：外观与交互 / 下载与安装 / 关注与更新 / 存储与缓存 / 日志与诊断 / 关于与更新。\n"
                    + "· 开关一律右侧 Switch，标题不再写「· 已开启（点一下关闭）」；可跳转项右侧是 ›，选择器右侧显示当前值。\n"
                    + "· 「清空已完成记录」「继续全部任务」移出主页面，收进「下载任务 · 进度与历史」子页，并且都要二次确认。\n"
                    + "· 「检查更新 / 自动检查本软件更新 / 本版更新内容 / 软件介绍」合并进「关于与更新」组；\n"
                    + "  主页面只剩一行「应用更新 v2.16.10」，点一下立刻查 Release。\n"
                    + "· 两个自动检查改名区分：「自动检查关注资源更新」与「自动检查软件自身更新」。\n"
                    + "· 只读状态改紧凑行：root 状态、应用列表识别数量、缓存大小都变成右侧小字；\n"
                    + "  长路径不再铺在首页，移进「保存目录」子页（每条路径可打开 / 复制）。\n"
                    + "· 高级模式：默认收起 root 检测、应用列表识别、单线程下载、源码自动解包；\n"
                    + "  「日志与诊断」里一个开关展开，或在版本号上连点 5 次。\n"
                    + "· 所有开关仍读写原来那套 Prefs 方法，SharedPreferences key 一个没改，升级不丢设置。\n",

"v2.16.9\n"
                    + "· 应用自更新补齐为一整套：只认 GitHub Releases（bgz2730/xunliu-downloader），不需要自建服务器。\n"
                    + "· 检查：GET /repos/…/releases/latest 走现有 GithubClient（api.github.com 与 kkgithub 竞速、缓存、限流闸门、\n"
                    + "  Token 只发官方域名），这条请求单独用 6s/8s 短超时；解析 tag/name/body/assets/html_url。\n"
                    + "  版本比较优先 versionCode（Release 正文写一行 versionCode: 154 即可，认全角冒号/下划线/等号），\n"
                    + "  没写才退回 tag 的 SemVer；只有远端严格大于本机才算可更新。\n"
                    + "· 节流与记忆：自动检查 12 小时一次（失败 30 分钟后再试）；启动/回前台各试一次；\n"
                    + "  记 lastCheckMs / lastPromptedVersion / skippedVersion，同一版本不重复弹。\n"
                    + "· 弹窗：本机→最新、versionCode、APK 大小、更新说明（12 行截断）；\n"
                    + "  按钮：立即更新 / 跳过此版本 / 去 GitHub 查看（没 APK 资产时变成「去 Release 页下载」）。\n"
                    + "· 下载：复用下载引擎（镜像测速/断点/换线/通知），这条任务带 skipAutoInstall，\n"
                    + "  不让引擎「下完就自动装」抢先——必须先校验。\n"
                    + "· 校验五项：文件大小、可选 sha256（正文写 sha256: <64位>，没写跳过）、APK 包名一致、\n"
                    + "  APK versionCode 严格大于本机、签名与本机已装版本一致；任一不过 → 删文件 + 报错，不拉安装。\n"
                    + "· 安装：先查「安装未知应用」权限，缺则引导到系统设置；有权限走 FileProvider + ACTION_VIEW。\n"
                    + "· 日志补齐 update.*：check.start / check.end / found / none / fail / prompt / skip /\n"
                    + "  download.start / download.progress（每 10%）/ download.ok / download.fail / verify / install。\n",

"v2.16.8\n"
                    + "· 同一份日志包（13 个会话，2.16.0→2.16.6）横向重读后，只剩三处判级不对：内容正常，级别却是 WARN。\n"
                    + "· 问题1 page.resume 把「后台待得久」当成「切回慢」：判慢条件里带 bg_ms >= 3000，\n"
                    + "  于是「后台待了 114 秒、切回来只走 26ms」也打 WARN（2.16.6 会话里 3 条全属此类）。\n"
                    + "  现在只看 total >= 300ms 或首帧没来；bg_ms 照样记录并带 hint，只是不再参与报警。\n"
                    + "· 问题2 redact.check 每次启动一条 WARN：内容是「脱敏自检 5/5」全通过。\n"
                    + "  现在 5/5 写 INFO，只有 <5（真有 PII 没被替换）才 WARN —— 报警恢复成「报警」。\n"
                    + "· 问题3 dl.route 单线程模式写 WARN：单线程是设置里的排障开关，用户主动选的。\n"
                    + "  改为 INFO；分片模式本来就是 INFO，两条分支现在一致。\n"
                    + "· 复核已修的：mem.sample / pool.state 在 2.16.4 起就是 INFO（旧日志里的黄字是 2.16.0–2.16.3 留下的）；\n"
                    + "  anim.end、frame.histogram、net.fail 的误报已由 2.16.7 处理；dl.fail 全包仍是 0 条。\n",

"v2.16.7\n"
                    + "· 照着 1652 那份日志逐条改：三个误报/噪声源头 + 一个真超时 + 两处口径。\n"
                    + "· 问题1 anim.end 报警太松：判级从「掉 ≥2 帧或 >5%」改成「掉帧率 ≥15% 或 掉 ≥6 帧」。\n"
                    + "  日志实测 36 条 anim.end 有 16 条 WARN，全是 24/28、25/28 这种掉 2–4 帧（7%~14%，120Hz 正常抖动）；\n"
                    + "  真卡的只有 27/38（掉 11）、26/40（掉 14）、24/40（掉 16）。数据一条不少，只是不再报警。\n"
                    + "· 问题2 frame.histogram 仍 5 秒一条（260 行日志里 25 条）：门槛「slow>0」在 120Hz 上几乎恒成立\n"
                    + "  （每 5 秒总有 5–10 帧 >16ms，占比 0.9%~1.8%）。现在窗口 5s→10s，并要求「慢帧 ≥2% 且 ≥4 帧」\n"
                    + "  或「最差帧 ≥50ms」或真有冻帧或窗口跨后台才落盘；全绿窗口仍是 60 秒一条快照。\n"
                    + "· 问题3 crash.prev 误报：0617 那次用户在 22:18:27 正常 page.exit 切后台（还打了 mem.trim），\n"
                    + "  进程随后被系统清掉，下次启动却报 ERROR「上次进程在前台时异常结束」—— 因为 fg 只在 15 秒心跳时落盘，\n"
                    + "  切后台那一秒被杀，文件里留的还是前台 true。现在 App 的 onStart/onStop 直接调 LastRun.setFg()：\n"
                    + "  标记立刻落盘，「后台被回收」只会是 WARN 而不是崩溃。\n"
                    + "· 问题4 真超时：日志里 api.github.com 一个关注仓库卡了 27.1 秒才 net.fail(timeout)，整轮关注检查被拖住。\n"
                    + "  GithubApi 的接口请求超时 12s/25s 收紧到 8s/12s（接口都是几十 KB 的 JSON，连上 8 秒不吐就该换线）。\n"
                    + "· 问题5 手动「检查更新」连点：3 秒点 4 次弹 4 次 toast。加 800ms 合并。\n"
                    + "· 问题6 render.thread 两处口径：\n"
                    + "    · fps 的分母改成「前台毫秒」—— span 32s/50s/39s 的窗口以前报 18.1/17.1/29.6fps（假低帧率），\n"
                    + "      因为切后台期间没有帧回调但 span 还在走；现在跨后台窗口会标 partial:1，fps 只用前台时间。\n"
                    + "    · who 加「wait」一档：出现过 who:gpu 但 GPU 只有 3ms、等 vsync 34ms 的条目，\n"
                    + "      「等 VSYNC/交换缓冲」不是 GPU 在算，单列一档才不把人往 GPU 优化上带。\n",

"v2.16.6\n"
                    + "· 本版加「系统更新」：软件绑定自己的仓库，GitHub 发了比本机新的版本就弹窗，点一下就下、下完直接装。\n"
                    + "· 更新检查绑仓库（不再需要手动填）：AppConfig.SELF_REPO = bgz2730/xunliu-downloader，出厂即绑。\n"
                    + "    · 以前 UpdateChecker.repo() 读的是一个空偏好，于是「更新通道：未配置」，必须长按更新卡片手填才有用。\n"
                    + "    · 现在 repo() 先读本机覆盖值，为空就回落到 SELF_REPO —— 装完就能收到更新，也仍然支持长按改成本机专用。\n"
                    + "· 检查更新的网络层换成现成链路：官方通道不再自己 new HttpURLConnection 直连 api.github.com（国内常年超时），\n"
                    + "  改走 GithubClient.api —— api.github.com 与 api.kkgithub.com 竞速、5 分钟接口缓存、限流保护、有 Token 就只走官方。\n"
                    + "· 自动检查 + 自动弹窗（SelfUpdate）：启动后 2.5 秒检查一次（等首帧之后，不抢启动带宽），之后最少 6 小时一次；\n"
                    + "  失败 30 分钟后再试，不消耗额度。发现新版弹浅色玻璃卡：本机 → 最新、更新内容（限 12 行）、立即更新 / 稍后 / 跳过此版本。\n"
                    + "  「跳过」记的是版本号，同一版本不再自动弹，手动检查仍会弹。\n"
                    + "· 下载直接复用下载引擎：镜像测速、断点续传、进度通知、下完自动弹系统安装器都是现成的；\n"
                    + "  资产优先挑给本机用的 -xl.apk，没有才用第一个 apk。\n"
                    + "· 应用列表权限可见化：QUERY_ALL_PACKAGES 早就声明了，但「到底读没读到」以前只能靠猜。\n"
                    + "  设置里新增一行「应用列表识别 · 已读到 N 个（第三方 M 个）」，读不到就明说去系统设置允许「所有应用」；点一下直接跳到本软件的权限页。\n"
                    + "  软件介绍页同步多一行同样的状态。\n"
                    + "· 设置里新增「检查更新」（立即查）与「自动检查本软件更新」（开关，重新开启会顺手清掉「跳过」）。\n"
                    + "· 日志：新增 update.check（ms/manual/repo/local/local_vc/remote/newer/err）与 update.action（show/later/skip/download/...），\n"
                    + "  回答「为什么没弹更新提示」不用再猜。\n"
                    + "· GitHub Release 继续同时上传 APK 与该 tag 的源码包（tools/publish.sh 自动完成）。\n",

"v2.16.5\n"
                    + "· 这版不加功能，只修「同一个词在两处含义不同」和「日志比变化还频」。公共字段没动。\n"
                    + "· 问题1 frame.histogram 的 frozen 语义冲突（frozen:27 配 h50:0 看着像自相矛盾）。原因：frozen 装的其实是「被排除的跨后台间隔段数」，这些段根本不进任何分桶。改法：拆成两组 —— bg_gap_segments / bg_gap_ms（跨后台段数与毫秒，不进分桶）+ frozen_frames（前台单帧 ≥700ms 的冻帧数，会计入 h50，与 frame.stall 同门槛）；msg 同步写成「冻帧(≥700ms) N · 另排除 M 段跨后台间隔(Xms)」；旧名 frozen/frozen_ms 保留一版别名，2.17 删。\n"
                    + "· 问题2 render.thread 的 dup 与 max_ms。\n"
                    + "    · dup 与 frames 相等是因为「窗口和子 Surface 各回调一次」，被去重丢掉的重复回调数约等于唯一帧数属正常，不代表帧数翻倍；改名为 dup_skipped（旧名保留），判断真实帧率看 fps。\n"
                    + "    · max_ms:12 配 max_main_ms:1 / max_gpu_ms:4 不是矛盾：12 是「vsync → 这一帧呈现完成」的总时长，1+4 只是其中的主线程与 GPU，差额是等 VSYNC 与交换缓冲。改法：新增 max_total_ms（= max_ms，名字说清）与 max_wait_ms（总-主-GPU），msg 写成「峰值 12ms 总（主 1 / GPU 4 / 等vsync与交换 7）」。\n"
                    + "· 问题3 store.batch 的 max/fill/page 说不清。max 是累计上限不是每批上限。改法：并给 max_total（同值，名字说清）与 batch_cap（每批目标 10 条），新增 pool_total（池里现有几条，已去重）/ remaining（离上限还剩几条）/ exhausted（1 = 已要不到新东西，滑到底不再请求，换一批复位）。\n"
                    + "· 问题4 换线路看不出「卡了多久、新镜像测过速没有」。改法：dl.hop 与 fallback.mirror 补 stuck_ms（这条线路最后一次有进展 → 判定该换，过了多少毫秒）、first_hop（1 = 首跳）、hop_seq（第几次换）、probe_on（0 = 本轮没测速，换哪条都是盲选）；配合已有的 blind/probed，能直接判断「慢是盲选造成的」还是「新镜像本身不行」。\n"
                    + "· 问题5 降噪：click.trace.stage 只有慢点击才发（总耗时 ≥120ms 或任一阶段 ≥60ms），快点击只留 ui.click + click.trace.end，end 用 stages/stages_logged 说明有没有展开；render.thread 采样 5 秒 → 10 秒；frame.histogram 全绿快照 30 秒 → 60 秒（异常窗口仍立刻落盘）。\n"
                    + "· 问题6 首页黑块：2.16.3 之后没再复现，这版没有加 ui.placeholder（一条只在骨架显隐时触发的事件与降噪方向相反）。真再出现时再加，字段计划 page / action / color / reason。\n",

"v2.16.4\n"
                    + "· 这版是「体检报告里的阶段1（P0）」：首页换一批的残留闪动、下载去重与计时口径、启动重复事件与分段、日志噪声。不改架构、不改日志公共字段。\n"
                    + "· 问题1 首页换一批还有三处残留：\n"
                    + "    · 骨架没有延迟：数据 200ms 内就回来也先闪一下浅色骨架。改法：showSkeleton 延迟 200ms 才显示，数据到了就 removeCallbacks 撤掉（快网一次都不显示）。\n"
                    + "    · 换一批用 notifyDataSetChanged 整表重绑 → 滚动位置跳、行闪。改法：DiffUtil（id = 仓库全名）算最小更新，只动真正变了的行；失败时兜底回 notifyDataSetChanged。\n"
                    + "    · 连点 5 次 = 5 个 GitHub 请求（匿名额度 10 次/分钟）。改法：换一批/加载更多 600ms 节流，被丢弃的点击记一条 store.throttle。\n"
                    + "    · 候选池只有第 1~8 页随机，放宽到 1~12 页（同一分类里重复抽到同一批仓库的概率下降，去重后能上屏的更多）。\n"
                    + "· 问题2 下载去重只看 URL：同一个文件从两条镜像、两个版本页点进来会各建一个任务、下两遍。改法：去重键改成「仓库 + 文件名」（repo|name 小写），URL 相同仍算同一个（老任务兜底）；dl.dup 的 why 现在是 same-repo-name / same-source，并带 key 说明命中的是哪一种。\n"
                    + "· 问题3 下载的两个时长看着自相矛盾：dl.hop 的 elapsed_ms 是「任务总时长」，dl.stall 的 elapsed_ms 是「这条连接开了多久」，名字一样量纲不同。改法：dl.stall 补齐 conn_ms（= elapsed_ms，名字说清）和 task_ms（任务总时长，与 dl.hop 同起点），dl.hop 把重复的 ms 字段换成 task_ms。\n"
                    + "· 问题4 失败之后只能等用户手动点「重试」。改法：判失败（60 秒零进展）时 dl.fail 带 retryable:true，并安排一次自动重试（30 秒后，任务仍是失败且没人动过才动手，每个任务只自动重试一次），重试记一条 dl.retry。顺带删掉换线分支里 meta 取两次、m[2] 计数没人读的死代码。\n"
                    + "· 问题5 启动：同一个窗口被两次设置高刷 —— DisplayWatch.requestHighFrameRate 用 preferredDisplayModeId 设过一次（还记了 fps.request），Ui.highRefresh 又用 preferredRefreshRate 覆盖一次，日志里的 requested_hz 不是最终生效值。改法：删掉 MainActivity 里的 Ui.highRefresh 调用，高刷只留 DisplayWatch 一个入口。\n"
                    + "· 问题6 启动分解只有三段（App / Activity / 首帧），inflate 和 measure 混在一起。改法：app.ready 拆成 process_ms / app_ms / act_ms / inflate_ms / layout_ms / first_frame_ms 六项 + sum_ms 对账，并加一次性 guard（转屏重建不再刷一条）。注意口径变化：app_ms 现在只算 Application.onCreate 本体，进程段单独给 process_ms。\n"
                    + "· 问题7 日志噪声：\n"
                    + "    · frame.histogram 以前每 5 秒无条件一条，120Hz 静置一小时约 700 条全绿。改法：只有 slow>0 / frozen>0 / 最差帧≥33ms / 残缺窗才落盘，全绿窗口每 30 秒留一条快照，级别降到 INFO。\n"
                    + "    · perf() 不传级别时默认 WARN，于是「task.xxx 耗时 320ms」「内存采样」「render.thread」「池水位」这些正常流水都冒黄。改法：这几处显式传 INFO；真告警（帧卡、jank.window、fps.drop、滚动卡、慢页面、ANR 嫌疑）继续走 WARN/ERROR。\n"
                    + "    · 一次进页面会落两条同样的信息（page.open + page.enter）。改法：删掉无条件的 page.open，慢页面（>400ms）仍留一条 page.open（PERF）。\n"
                    + "· 验证：连点「换一批」5 次只发 1 次请求且无黑块/无滚动跳动；store.batch 的 shown 稳定 ≥6；同一文件两条镜像只出现 1 个任务 + 1 条 dl.dup(key:repo|name)；拔网 60 秒后 dl.stall 的 conn_ms ≤ task_ms；冷启只有一条 app.ready 且六项之和等于 sum_ms；静置 1 分钟 frame.histogram 从 12 条降到 2 条。\n",

"v2.16.3\n"
                    + "· 这版只修「首页随机推荐」：浅色主题下换一批闪出 3 个深灰/黑色圆角块、推荐长期只有 3 条。\n"
                    + "· 问题1 黑块先定位：它不是图片占位、也不是卡片背景，就是骨架屏 SkeletonView（正好 3 行、93dp 高、22dp 圆角）。\n"
                    + "    · 原因一：骨架底色是「5% 透明的深色 #0B1220」，只要 alpha 在别处被抬高一次（旧代码 setAlpha(200)→setAlpha(255) 就把深色底当成不透明色用了），整块立刻变近黑；\n"
                    + "    · 原因二：那道光扫过去用的是 LinearGradient + Shader，起点坐标在控件外面（x<0）配合 CLAMP，部分 GPU 驱动直接把整块填黑；\n"
                    + "    · 原因三：showSkeleton 用 animate().alpha(0→1) 显隐，View 级 alpha 会给骨架挂一层硬件层，半透明内容进硬件层再合成，是黑块的第三个来源。\n"
                    + "    · 改法：骨架改成纯色绘制（浅色主题 #EEF4FA 卡片 / #E2ECF5 文字条，深色主题 #1B2027 / #242A33），删掉 Shader，呼吸只改 Paint 的 alpha（0.62~1.0）；显隐改直接 setVisibility，不再挂硬件层。\n"
                    + "· 问题2 换一批把列表清空再铺骨架，等于让用户看空窗。\n"
                    + "    · 改法：stale-while-revalidate —— 已经有一屏卡片时，换一批只改文案「正在换一批…（旧内容先留着）」，旧卡片原地不动，新数据到了再整体替换；只有一条都没有时才铺骨架。失败（限流/断网）也保留旧的。\n"
                    + "· 问题3 推荐只有 3 条，两个真原因都修了。\n"
                    + "    · 原因一：补量分支在「只到 3 条」时就先 showRepos 上屏，后面补的过程又因为 from=shownRepos.size() 而插不进去，于是停在 3 条。改法：换一批时补够 REC_MIN(6) 条才上屏（最多补 3 轮），加载更多才允许边补边看。\n"
                    + "    · 原因二：接口失败的兜底是 ApiCache.any(\"…/search/repositories?q=\")，前缀匹配「同类接口最新一条」，可能取到你上一次窄搜索（只出 3 个）的响应，和当前关键词毫无关系。改法：兜底只认同一个关键词的旧响应（不同页也算），没有就照实报错、保留上一批。\n"
                    + "    · 数量配置：REC_BATCH=10（目标）、REC_MIN=6（最少）、REC_FILL=3（最多补几轮）、REC_MAX=30（累计上限），首屏 SHOW_CHUNK=10；「加载更多」恢复可用，接下一页、不清空、不闪骨架。\n"
                    + "· 问题4 图片/卡片占位：头像 ImageView 原来不设背景，图片没来之前整块完全透明，浅色页面上像破洞、深色设备层上发黑。改法：头像位垫一层浅色圆底（cardFlat 25dp），卡片本身是单层不透明浅色圆角，不用多层半透明。\n"
                    + "· 新增日志 store.batch（INFO）：记录这一批原始返回几条（got）、真正摆出来几条（shown）、补了几轮（fill）、用的哪一页（page）。下次「又只剩 N 条」时直接看这条就能定位是接口给的少、还是被我们自己截的。\n",

"v2.16.2\n"
                    + "· 这版修 2.16.x 新日志的四处「指标本身算错了」，不加功能。\n"
                    + "· 问题1（优先）input.latency 全部 WARN（0/2/4ms 也报）。原因：走的是 perf() 那个一律 WARN 的入口。\n"
                    + "    · 改法：新增 Logx.perf(level, …) 按阈值判级 —— ≤16ms INFO、>16ms WARN、>50ms ERROR（永远落盘，不受日志级别影响）。\n"
                    + "· 问题2 render.thread 的 frames:1124 在 120Hz/5 秒里不可能（最多 600），且 draw_ms:0 却 max_ms:48。\n"
                    + "    · 原因一：同一帧被回调了两次（部分 ROM 上窗口和子 Surface 各报一次），代码逐次 n++，于是帧数翻倍。\n"
                    + "    · 原因二：每帧耗时先除以 1000000 再累加，draw 只有 0.6ms 时每帧都被截成 0，平均值恒为 0；max_ms 取的却是同一帧的真实总时长，所以「0 却 48」不是矛盾，是截断。\n"
                    + "    · 改法：用 INTENDED_VSYNC_TIMESTAMP 去重（同一帧这个值相同），帧数只数唯一帧并加 dup 说明去重了多少；耗时改成微秒累加、最后除，保留一位小数；max_ms 明确是「最慢一帧的总时长」，另加 max_main_ms / max_gpu_ms 直接给出那一帧是主线程还是 GPU，who 改按峰值判（看平均会得出「主线程 0ms」这种废话）。另加 span_ms / fps 自查。\n"
                    + "· 问题3 frame.histogram 的 r1-r5 与毫秒桶边界不同（(2×,3×] 是 17~24ms，h16_32 是 17~32ms），看着像矛盾。\n"
                    + "    · 改法：删掉 r1..r5，只留毫秒桶；新增 slow（超 2×budget 的帧数，恒等于 h16_32+h32_50+h50，可对账）。frozen 补 frozen_ms，msg 写明「另排除 N 段跨后台间隔(Xms)」—— frozen 本来就不进任何分桶，所以 frozen:27 与 h50:0 不矛盾。\n"
                    + "· 问题4 动画掉帧里有一半是算出来的假数：expect_frames 按 budget_ms(整数 8ms) 算，120Hz 真实周期是 8.33ms。\n"
                    + "    · 230ms 动画真实 27 帧，expect=round(230/8)=29 → 每次「掉 2」；改按 1000/hz 算，expect=28 → 掉 1（INFO）。300ms 动画同理从「掉 2」变成「掉 0」。\n"
                    + "    · 真掉帧（frames:24/29）定位到「冷启动面板在动画第一帧里 rebuild」：改成先建内容再启动淡入，动画期间主线程只跑 alpha/scale。\n",

"v2.16.1\n"
                    + "· 这版只修 2.16.0 新加的日志本身的五处口径问题（都是新代码自相矛盾），不加功能。\n"
                    + "· 问题1（优先）click.trace.end 的 draw_ms 与 ui.click 对不上、且和 total_ms 自相矛盾（10 = 7 + 9？）。\n"
                    + "    · 原因：链路里的 draw_ms 写的是「按下 → 画完」的累计值，而 ui.click 的 draw_ms 是「首帧 → 画完」的差值。同一个名字、两种口径，必然对不上。\n"
                    + "    · 改法：ClickTrace 收尾时把 cost / first / draw 三个数直接交给链路（ClickChain.frames），end 直接用这份数，不再自己按打点时刻另算；并把定义写死为「total_ms = 首帧 + 绘制」。另加 draw_src 标明这份数是来自 ui.click 还是 stage 兜底，自查口径用。\n"
                    + "    · 顺带：slowest_stage / slowest_ms 原来按「累计值」比，永远是最后一个阶段最慢；改成按阶段耗时比。\n"
                    + "· 问题2 frame.histogram 的毫秒桶和倍数桶互相矛盾（r1:404 但 h8:0）。\n"
                    + "    · 原因：h8 用的是严格小于（dt < 8），而 dt 是整数毫秒 —— 120Hz 正常帧 8.33ms 截断成 8，永远不满足 <8，于是「120Hz 上 h8 恒为 0、全堆在 h8_16」。\n"
                    + "    · 改法：毫秒桶改成闭区间上界（≤8 / ≤16 / ≤32 / ≤50 / >50），和倍数桶 r1（≤1×budget，budget=8）完全同界；msg 改成直接写「≤8ms:.. ≤16ms:..」，不再写「≤1×」这种要心算的表述。\n"
                    + "· 问题3 Tab 动画期间掉 1-2 帧（300ms 掉 2、225ms 掉 1，对应 h16_32 那 2 帧）。\n"
                    + "    · 原因一：setNavTab 每次切换都 findViewById ×12、new 一个 GradientDrawable、4 个 setColorFilter、4 个 setTextColor + setFakeBoldText + invalidate —— invalidate 让导航栏在动画第一帧整条重绘，正好和 Fade Through 抢那一帧。\n"
                    + "    · 原因二：HomePanel.show() 无条件 rebuild() → buildFollow() → 全量检测 + 排序（大量 IPC），也落在动画首帧上。\n"
                    + "    · 改法：导航的视图/背景/颜色全部缓存，选中项没变就直接返回，只改真变了的；面板已有内容时动画期间不动它，动画结束后再按签名决定要不要重建（数据没变就什么都不做）；GH 拉取、消息已读写 prefs、角标刷新也一并挪到动画后。\n"
                    + "· 问题4 click.trace.end 16ms（>2×budget）却没有 slow 标记。改法：加 slow（total_ms > 2 × budget_ms）与 budget_ms，msg 里超过门槛也标出来，和 jank.window 用同一把尺。\n"
                    + "· 问题5 anim.end 掉 1 帧就 WARN 偏吵。改法：新增 Logx.perf(level, ...) 入口（不受当前日志级别影响、永远落盘），掉 ≥2 帧或掉帧率 >5% 才 WARN，其余 INFO。\n",

"v2.16.0\n"
                    + "· 这版把前面两个轨迹剩下的第二、三步一次做完，另把长期欠的「僵尸任务 / 长按取消 / 零进展强制失败」和一批诊断项补齐。公共字段 t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d 一个没动，新字段全在 d 里。\n"
                    + "· 一、点击→窗口展示的阶段链（轨迹一第二步）\n"
                    + "    · 新增 click.trace.start / click.trace.stage / click.trace.end：一次点击按下时生成 clickId，之后 inflate / data / first_frame / draw / window_visible / anim_end 每个阶段各一条 stage（带 stage_ms、since_click_ms），结束时一条 end 汇总 total_ms / first_frame_ms / draw_ms / visible_ms / anim_ms / slowest_stage / exit。为什么要把 click_to_render_ms 拆开：13ms 和 47ms 都只是一个总数，看不出是「点击没被及时派发」还是「首帧已经画了但列表数据是空的」——这两件事的修法完全相反。\n"
                    + "    · 同一时刻只允许一条活跃链：上一次点击还没走完又点了一下，旧的按 exit=superseded 收掉，不丢日志也不让两条链的 stage 串在一起。超时（3 秒没到 first_frame）按 exit=timeout 收。\n"
                    + "    · 新增 window.visible：页面真正可见时记 page / from_click_ms / frames；新增 anim.end（动效侧共用）：转场/Sheet 结束时记 anim 类型、ms、dropped_frames。\n"
                    + "· 二、渲染侧与滚动（轨迹一第三步）\n"
                    + "    · 新增 render.thread：用 Window.addOnFrameMetricsAvailableListener 读系统给的逐帧数据，每 5 秒汇总一条 draw_ms（RenderThread）/ main_ms（主线程）/ gpu_ms（GPU，API 31+ 才有）/ max_ms / who（main 还是 gpu 慢）。以前只能看到「这一帧 30ms」，现在能分清是主线程在算还是 GPU 在画。\n"
                    + "    · 新增 scroll.jank：RecyclerView 一次滚动（拖拽或惯性）单独数帧，停下时记 page / distance_px / frames / slow / worst_ms / avg_ms —— 和全局 jank.window 分开，因为「滚动时卡」和「页面上随便哪一帧卡」是两个问题。\n"
                    + "    · 新增 input.latency：有触摸的那一帧记 down_to_draw_ms（按下到画出来）/ dispatch_ms / handler_ms / input_ms。\n"
                    + "· 三、动效（轨迹二第二步、第三步 + 整体提升）\n"
                    + "    · RepoSheet 上滑进入（translationY 100%→0，300ms，Emphasized Decelerate）+ 下滑退出（220ms，Emphasized Accelerate）+ 遮罩 alpha 0↔0.5；支持手势拖拽关闭：只在「起点在卡片顶部 88dp 内、竖向位移大于横向 1.5 倍、内部 ScrollView 已在顶部」时才接管，跟手改 translationY，松手超过 30% 高度或速度 >1000px/s 才关，否则 220ms 弹回。\n"
                    + "    · 预 inflate：RepoSheet 关闭后在后台线程提前把布局 inflate 好，下次打开直接用，300ms 动画里不再插入一次 30~60ms 的 inflate。\n"
                    + "    · 页面转场统一 Shared Axis X（旧页 -25% + alpha 1→0，新页 +25%→0 + alpha 0→1，进 300ms / 退 250ms），写在 res/anim 里由主题统一挂，不再逐个 Activity overridePendingTransition；返回时反向。\n"
                    + "    · elevation 收成 M3 token（Ui.elev，6 级 0/1/3/6/8/12dp），列表卡片用 level1；列表首次铺行用 35ms 错峰的浮入（alpha + 6dp 位移），不再「啪」一下全出现。\n"
                    + "· 四、下载侧遗留（僵尸任务那一版真正落地）\n"
                    + "    · 反向僵尸：任务状态已经不是 RUNNING、下载线程却还活着 → 判定 zombie，强制收工并断开连接（以前只会回收「状态在跑线程没了」这一种）。\n"
                    + "    · 累计零进展 60 秒直接判失败：跨线路累计（换线路不清零），错误信息写清「换了 N 条线路都没收到一个字节」，并落 dl.fail 带 zero_ms / hops。以前的 10 秒重连只处理「连着但不动」，处理不了「每条线都连不上」。\n"
                    + "    · 长按任务行 → 暂停（保留进度）/ 取消并删除文件，文案和实际行为对齐（cancel 会删半截文件，所以写「并删除文件」）。\n"
                    + "· 五、诊断补全（长期欠的项）\n"
                    + "    · 新增 app.ready：启动分解成 app_ms（Application）/ act_ms（Activity onCreate）/ first_frame_ms（到第一帧提交）。\n"
                    + "    · 新增 mem.sample（60 秒）：Java 堆 / Native 堆 / PSS / 系统可用 / trim 等级；每 5 分钟顺带一条 log.health（队列积压、丢弃数、文件数、总大小）——日志自己把内存拖垮时，这条能说明白。\n"
                    + "    · 新增 pool.state（10 秒）：Job 数 / 活线程 / 存活连接数 / 各状态任务数。\n"
                    + "    · 新增 redact.check：启动时用样本自查手机号/邮箱/token/Bearer/JWT 五类脱敏是否还生效。\n"
                    + "    · env.snapshot 补 schema（日志版本号 3）/ buildDate / pkg / firstInstall / lastUpdate / elapsedMs / dns / proxy —— DNS 和代理是「加速站全挂」时最先要看的两个字段。\n"
                    + "    · 动态日志级别接到设置：开「详细记录」就放开 INFO，关掉只留 WARN 以上，不用再装专用包抓日志。\n"
                    + "    · 崩溃前环形缓冲 40 → 120 条。\n",

"v2.15.0\n"
                    + "· 这版不加新功能，只把 2.14.0 第一步里被日志证明是「假数据」的四处修掉（都是新代码自身的 bug）。\n"
                    + "· 问题1（优先）fps.drop 判出假掉帧：日志里三条 `帧率 73.6/120Hz（61%）· background`，但同时 `frames:368`、`pg:MainActivity` —— 前台明明在渲染，却被标成「后台」。\n"
                    + "    · 根因一：窗口结算时用常量 5000ms 当分母。那条窗口其实「前台渲染 2 秒 + 切后台 10 秒」，回来第一帧才发现该结算，368 帧除以 5 秒 = 73.6fps，全是假的。\n"
                    + "    · 根因二：归因看的是「结算那一刻在不在前台」，而结算发生在刚回前台的第一帧，于是被判 background。\n"
                    + "    · 改法：sample() 里累计 winFgMs（每帧间隔减去落在后台的毫秒），帧率分母改成 fgMs；归因改成看「后台占窗口跨度的比例」（>10% 才算 background）；跨后台的残缺窗口（span > 1.5×5000）只记 frame.histogram 并标 partial:1，不判 fps.drop、不判 jank.window。\n"
                    + "· 问题2 thermal.state 启动假事件 + 级别错：`刷新率 120.0→120.0Hz（thermal_0）`、`before_mode:-1`、WARN。根因：注册热状态监听时系统会立刻回调一次当前状态，代码把它当成「变化」；而 before_mode 还没初始化就是 -1。\n"
                    + "    · 改法：lastThermal 用 Integer.MIN_VALUE 表示「未建基线」，第一次回调只记不落盘；状态相同直接 return；thermalState() 里再兜一道「before/after 刷新率、mode、省电全都没变就不记」；级别从 WARN 降到 INFO（这是信息，不是警告）。\n"
                    + "· 问题3 anim.end 出现假动画：日志里反复出现 `动画 tab · 1ms · 0/1 帧（掉 1）`。根因：收面板走 fadeThrough(host, null)，代码在「in 为 null」的分支里立刻 end()，而 out 的动画结束时 endAction 又调一次 end()（被 done 挡住）—— 于是真动画（220ms）反而没有日志，留下一条 1ms 的假记录。\n"
                    + "    · 改法：加 started 标记，只有「真的一个动画都没启动」时才立刻 end；有动画就等它自然结束。\n"
                    + "· 问题4 frame.histogram 在 120Hz 上分不出正常/掉帧：h8（<8ms）恒为 0，几乎所有帧堆在 h8_16 —— 因为桶边界 8/16/32/50 是按 60Hz 设计的，120Hz 的正常帧间隔是 8.3ms，天然落进「8-16」这一桶。\n"
                    + "    · 改法：保留你指定的绝对毫秒桶 h8/h8_16/h16_32/h32_50/h50（兼容），**新增按预算分桶** r1~r5（≤1× / ≤2× / ≤3× / ≤6× / >6× budget），120Hz 上「8.3ms」落 r1、「9ms」落 r2，一眼能分；msg 也改成按预算描述。同时补 fg_ms / span_ms / partial 三个诊断字段。\n"
                    + "· 顺带修一个显示问题：`actual_hz:73.5999984741211` —— 代码写的是 `Math.round(x*10)/10f`（float），但 JSONObject 只有 put(String,double)，float 被自动升成 double，于是打出 float 的二进制真值。改成 /10.0（double）后就是 73.6。\n"
                    + "· 日志里确认没问题的（这版不动）：display.mode 120Hz/预算 8ms/支持 60/90/120 正确；fps.request 请求 120 实际 120 成功；Tab 动画 220~245ms、掉 2-6 帧（120Hz 满帧 26-29）；jank.window p95 9ms、p99 9ms、577 帧只有 3 帧超 16ms —— 渲染侧是干净的。第一次打开仓库面板那条 388ms/5 帧是首次构建面板，属于数据/布局，不在动画本身。\n",

"v2.14.0\n"
                    + "· 本轮两条线各做第一步（日志侧「高帧率适配」+ 动效侧「Tab 切换与按压缩放」），都只动日志/动效层，不改架构、公共字段一个没动。\n"
                    + "· 轨迹一（日志·第一步：高帧率适配）\n"
                    + "    · 新增 display.mode：启动和刷新率变化时记 refresh_hz / supported_hz（这块屏支持的所有档）/ mode_id / mode_count / power_save / thermal / trigger（start·mode_change·power_save·thermal）。以前所有关于「卡」的判断都默认 60Hz，可这块屏可能是 90 或 120Hz —— 那 20ms 的一帧在 60Hz 上算正常、在 120Hz 上已经是掉了两帧。\n"
                    + "    · 新增 fps.request：App 启动时主动向系统要最高刷新率，记 requested_hz / actual_hz / way / mode_id。用 setPreferredDisplayModeId（API 23+，挑支持档位里刷新率最高那个）实现 —— Window.setFrameRate 要 API 30，minSdk 24 用不了。actual_hz 由 DisplayManager 回读，请求被 ROM 拒时一眼看得出来。\n"
                    + "    · 改造 jank.window：慢帧门槛不再写死 32ms，改成 slow_ms = 2 × budget_ms（budget_ms = 1000/refresh_hz）；d 里新增 refresh_hz / budget_ms / slow_ms / slow_pct（一位小数）/ p95_ms / p99_ms / samples。ratio 保留（百分比整数），老日志的读法不变。\n"
                    + "    · 新增 frame.histogram（每 5 秒窗口一条）：把帧间隔按 <8 / 8-16 / 16-32 / 32-50 / >50ms 五个桶计数（h8/h8_16/h16_32/h32_50/h50），带 refresh_hz / budget_ms / slow_ms。为什么直方图和慢帧计数是两件事：count 只说「30 帧里 5 帧慢」，直方图说「这 5 帧慢在 20ms 还是 200ms」——前者是比例，后者是形状，修法完全不同。\n"
                    + "    · 新增 fps.drop：窗口内实际帧率低于屏幕刷新率（实际/目标 < 0.85）时记 target_hz / actual_hz / ratio / reason（thermal 热降频 / low_power 省电 / background 后台 / unknown），带 window_ms / worst_ms。和 jank.window 的分工：jank.window 抓「某一帧特别慢」，fps.drop 抓「整体帧率被系统压下去了」——后者往往是外面限的，改代码没用。\n"
                    + "    · 新增 thermal.state：温度状态或省电模式变化导致刷新率变化时记 before_hz / after_hz / before_mode / after_mode / thermal / power_save；另有 fallback 的 refreshFromSystem()，API 24~28 没有热状态回调时退化成读模式指纹变化。\n"
                    + "    · 所有新事件都走 Logx 现成的异步队列（独立 writer 线程），帧回调里只做几个 int 累加，不碰 IO、不阻塞主线程。\n"
                    + "· 轨迹二（动效·第一步：底部导航 Fade Through + 列表按压）\n"
                    + "    · 新增 log/Motion.java：把 Material 3 的曲线和时长收成 token（EASE_STANDARD = FastOutSlowIn、EASE_DECEL、EASE_EMPH_DECEL、EASE_ACCEL；D_TAB 220ms / D_PRESS 100ms / D_ENTER 300ms / D_EXIT 220ms / D_FADE 200ms）。以前每个页面各写各的 animate()，时长 160/180/200/300 混着来，同一个 App 里切 Tab 和开面板手感都不一样。\n"
                    + "    · Tab 切换改用 Fade Through：旧面板 alpha 1→0 + scale 1→0.98（占 35% 时长），新面板 alpha 0→1 + scale 0.98→1（占 65%），总 220ms，曲线 FastOutSlowIn；从首页进面板时首页内容同时 alpha 1→0 + 微缩退场（hideQuiet，不另记一条动画）。没有用平移，是因为切 Tab 是同层级切换，平移会暗示「空间前后关系」。\n"
                    + "    · 列表 item / 卡片按压反馈：按下 scale 1→0.98、松开（含 CANCEL）回弹 100ms。用 OnTouchListener 但返回 false，Ripple、点击、长按、滑动全都不受影响；只改 scale，不碰 margin/padding（那会触发 requestLayout，滚动时必掉帧）。\n"
                    + "    · 新增 anim.end：一次动画播完记 anim（tab/sheet/page）/ ms / frames（实际帧数）/ expect_frames（按刷新率本该有）/ dropped_frames / budget_ms / refresh_hz。为什么数帧而不只记耗时：220ms 在 120Hz 上本该 26 帧，只画出 10 帧就是明显掉帧，光看耗时看不出来。\n"
                    + "· 共享骨架（两条线都用）：PerfWatch 的预算从 DisplayWatch 取，所以 App 里先装 DisplayWatch 再装 PerfWatch —— 否则第一批窗口会按默认 60Hz 判，高刷机器上漏报。\n"
                    + "· 本版仍是 2.14.0 的第一步；第二步（click.trace 阶段链 / window.visible / RepoSheet 上滑 + 手势关闭）、第三步（render.thread / scroll.jank / input.latency、页面 Shared Axis X）按你的要求下一步再做。\n",

"v2.13.0\n"
                    + "· 问题2（优先做了这题，因为它是这轮唯一白等的时间）：首跳测速 probe_ms:4001，占整次下载（11854ms）的 36%，其中约 3 秒纯在等一条已经死掉的镜像（hk.gh-proxy.com，http:0 / ms:0）把 4 秒窗口耗满。\n"
                    + "    · 改法一：单镜像首字节超时降到 1.5 秒（SPEED_TTFB_MS）—— 测速连接的 connect/read 超时也置成 1.5s，1.5 秒还没响应头就判这条 usable:false 并写 err:ttfb_timeout；\n"
                    + "    · 改法二：拿到首字节后再量满 1.2 秒（或读满 320KB）就收，不再傻等整轮窗口；\n"
                    + "    · 改法三：早收工（SPEED_GRACE_MS=800）—— 只要已经有一条可用成绩，剩下没回来的最多再等 0.8 秒。汇总里新增 stop 字段说明这轮是 all_done / grace / cap 怎么收的，ttfb_cap_ms 标明门槛。\n"
                    + "    · 效果：正常情况 probe_ms 会从 4001ms 降到 1.3~1.6s；最坏（全都慢）仍由 4 秒硬上限兜底。\n"
                    + "· 问题1（3 个镜像只有 1 条可用，fallback 会不会继续取 order 里其余线路）：会。lines 就是 Mirrors.candidates 的**全部**候选（那条任务最后 hop 到了 12/13），测速只覆盖最前面几条，后面换过去的都没测过。以前日志看不出这个区别，现在 dl.hop / fallback.mirror 都带 blind（true = 目标线路没测过速，盲切）+ probed（这轮测速覆盖了几条），文案也在盲切时补「（未测速盲切）」；同时测速条数从 3 提到 4，盲区小一点。\n"
                    + "· 问题3（click_to_render_ms 出现 70ms，点「关注」）：不是 bug，也不是 Activity 重建 —— 那条日志 render:frame / frames:2，没有伴随 page.enter（Tab 切换在当前 Activity 内完成），说明就是一次切 Tab 的提交慢。为了以后能直接定位，ui.click 再拆两个字段：first_ms（点下去到界面开始重绘）+ draw_ms（重绘到这一帧画完）—— first_ms 大 = 主线程忙（数据绑定/布局），draw_ms 大 = 绘制重。\n"
                    + "· 本版开始做僵尸任务（第一批）：\n"
                    + "    · 新增 dl.cancel + cancel(task, why)：先把 cancelled/abort 置位并 disconnect 所有连接（不再让线程往删掉的文件里写），再摘任务、删半截文件、释放 runningId、放行队列，最后打一条 dl.cancel（取消前状态 / 已下 / 线程是否还活着）。remove() 现在也走这个出口 —— 以前它不关连接、不释放 runningId、也不写日志。\n"
                    + "    · ticker 每轮开头 reclaimOrphans()：把「状态还在跑、Job 已经没了」的孤儿任务自动改成「已暂停 · 下载线程已丢失，点继续可续传」，并释放 runningId。这条不修的话，一条僵尸就能把 MAX_RUNNING=1 的队列永久堵死（点了没反应）。\n",

"v2.12.0\n"
                    + "· 问题1（优先）：dl.stall 报 stall:299663（299 秒），比任务总时长 ms:52765（52.7 秒）还大，也和 dl.hop 的 elapsed_ms:47555 对不上。原因：卡住时长是按「这个任务的 done 上次增长是什么时候」算的，那个时刻存在一张按任务 id 的独立表里 —— 只在 done 增长时刷新，换线路、重建任务都不清。而这条任务从 21:10:57 起 done 就卡在 2441216 一直没涨（正是连着换 12 条镜像那一段），于是它跨 hop、跨 flow 一路累加到 299 秒。\n"
                    + "    · 改法：卡住时长改成从「**本次连接**最后一次收到数据」算起 —— idle = now - max(lastByteAt, connAt)，并在 logStall 里用 task_ms 夹一道（stall 永远 ≤ 任务总时长）。那张按任务的表直接删掉，改用下载线程自己的 lastByteAt / connAt，天然跟着「新建连接」重置。日志同时给 stall（本次连接卡多久）/ conn_ms（这条连接开了多久）/ task_ms（任务跑了多久，与 dl.hop 的 elapsed_ms 同起点），三个数一眼能对上。\n"
                    + "· 问题2：dl.stall 的 d 里只有 traceId、没有 flowId（同段的 dl.hop / fallback.mirror / dl.route 都有）。原因：这条日志是主线程 ticker 打的，主线程没有绑定 flow，Logx 只能补全局的 traceId。改法：logStall 里显式 d.put(\"flowId\", job.flow.id)，和 watchStall 里那两条一样。\n"
                    + "· 问题3：第一跳 ghproxy.net 卡了 47.5 秒才换镜像。拆开看是两段：① 前 14 秒 —— 第一条线路 gh-proxy.com 首跳 10 秒零进展 + 首跳测速，属于正常判定；② 后 28.5 秒 —— 21:15:35.7 就已经正确判出「这条线路 5 秒零进展、要换」，但真正的 dl.hop 直到 21:16:04.2 才发生。根因是**掐不动**：连接原来要等 getResponseCode() 返回才登记进 conns，握手/等响应头阶段主线程手里没有连接可 disconnect，只能干等 9 秒连接超时 + 重定向再来一轮。\n"
                    + "    · 改法一：open() 之后立刻把连接登记进 conns（响应头之前），主线程判定后 disconnect 立刻生效；响应回来后再检查一次 abort/cancelled/paused，已经判定要换线路就立刻退出、不接着下载。\n"
                    + "    · 改法二：分片模式等 latch 时，abort/hopNow 置位最多再等 1.5 秒就跳出，不让某一条卡在握手里的分片拖住整次换线路；单线程续传跳过已下载字节的循环里也认 abort。\n"
                    + "    · 改法三：零进展判定改用「线路锚点」lineAt/lineDone（只在换线路和真正有进展时刷新），不再用「本轮尝试」的 connAt/connDone —— 同线路重连不会再把计时清零，避免「重连一次、10 秒重新数」把换镜像无限推迟。日志新增 line_ms（这条线路连续零进展多久）和 reconn（这条线路重连了几次）。\n",

"v2.11.0\n"
                    + "· 问题1（优先）：ui.click 只有「点了几次」，没有「这次点完多久才响应」，压测只能去翻 jank.window 反推（那讲的是单帧卡多久，不是一次点击等多久）。新增 click_to_render_ms：点下去记 t0，用 Choreographer 连等两帧（第 1 帧=点击那条消息跑完、界面开始布局，第 2 帧=这一帧已经画出来），到第 2 帧才落一条 ui.click，d 里带 click_to_render_ms（毫秒）/ render（frame 数帧 / page.enter 开了新页面 / timeout 兜底）/ frames / render_page；打开新页面时由 page.enter 就地收尾（Activity 启动比数帧准）。1.2 秒没等到帧按 timeout 收，不会丢。\n"
                    + "    · 按你的更正：**没有做任何点击去重**。连点时每条点击各算各的，互不覆盖（待收队列只限制最多挂 16 条，超了把最老的按 timeout 收掉，避免无限堆积）。\n"
                    + "· 问题2（测速样本 96KB 单位不明、两个镜像只差 1KB/s 没区分度）：样本从 96KB 加到 **320KB**（SPEED_SAMPLE_BYTES），d 里 sample 仍是 KB（兼容老日志），新增 sample_bytes 明确单位是字节；新增可用门槛 SPEED_USABLE_KBPS=50，d 里 usable 标出「这条能不能用」。排序也改了：先按可用性（有字节 > 只有握手 > 连不上），速度差 ≥10% 按速度，差 <10%（比如 158 vs 157）改用 order 索引决胜 —— 因为 order 本身就是 Mirrors 按历史成功率排好的，1KB/s 的差不足以推翻它。日志 msg 固定写「样本 320KB（仅用于排序）」，避免被当成真实下载速度。\n"
                    + "· 问题3（测速串行花 2.1 秒）：查了代码，**本来就是并行**的（chunkPool 同时提交三条 + CountDownLatch 等齐），你的日志也对得上 —— probe_ms:2195 ≈ 最慢那条 2091，而三条之和是 4591；串行的话 probe_ms 应该接近 4591。所以没改实现，改成**让并行可验证**：汇总那条新增 parallel:true、sum_ms（各条耗时之和）、n_usable，拿 sum_ms 和 probe_ms 一比就能看出是不是并行。\n"
                    + "· 问题4（两条 dl.pick 同名不同义）：拆开了。dl.pick 现在只表示「候选线路清单」（logPick：落盘时还没测速，只是 Mirrors 列出来的可用镜像 + order/n/done）；测速的明细和汇总都归 dl.speedtest，用 phase 区分 —— phase:\"line\" 每个候选一条（host/order/rank/chosen/ok/http/ttfb_ms/kbps/bytes/ms/err/usable/sample/sample_bytes/start_ms/probe_ms），phase:\"summary\" 整轮一条（speeds/chosen/best_kbps/n/n_ok/n_usable/sample/sample_bytes/parallel/sum_ms/probe_ms）。字段一个没删，老日志照旧能查。\n"
                    + "    · 顺带：每条测速明细加 start_ms（这条请求发起的时刻，相对整轮起点）—— 三条都接近 0 就证明是并行发的；ttfb_ms 各自从自己的 t0 算起（sampleSpeed 里每条各自取 System.currentTimeMillis()），不再有任何共用起点的可能。\n"
                    + "· 问题5（6.4 秒下载只打一条 60%）：dl.progress 规则改成「每 2 秒 **或** 进度涨 15 个百分点」就记一条（PROGRESS_MS 5000→2000，新增 PROGRESS_PCT_STEP=15）。快下载靠百分比触发（能打出 0/15/30/…），慢下载靠时间触发，两头都不漏。\n"
                    + "    · 顺手把「卡住判定」的状态从 plog 拆到独立的 stlog（plog 现在还要存上次百分比，两张表混用一个 long[] 会互相踩下标）。\n",

"v2.10.0\n"
                    + "· 问题1（优先）：同一份 zip 被并发下了两个任务（928ff09023 86s / 4208c25002 31s，重叠 36 秒）。addTask 新增去重：同源地址 + 同下载目录 + 未完成 → 直接复用已有任务（暂停/失败的顺手恢复），打一条 dl.dup（task/state/done/pct/why）；同时把并发上限压到 1，后来的任务进队列（dl.queue，action:wait/start + ahead + wait_ms），前一条收工自动放行。同一时刻只有一条在跑，不再互抢带宽。\n"
                    + "· 问题2（前 75 秒几乎没进展、hops:3 每次 15~20 秒）：① 串行下载（见上）—— 两个任务抢带宽时谁都下不动，单任务能到 3.5 MB/s；② 首跳测速其实已经落地，日志 20:38:22 那三条 dl.speedtest 就是它（order/rank/chosen/http/ttfb_ms/kbps 都在），这版没再改；③ 换镜像后的宽限期从 10 秒缩到 5 秒（HOP_GRACE_MS）：换线路本身就是「上一条已经废了」，没必要再原地等 10 秒，5 秒没数据直接切下一条。\n"
                    + "· 问题3（fallback.mirror 的 reason 与 dl.stall 不一致）：确认 Socket closed 是**结果不是原因** —— 那是 watchStall 主动 disconnect() 把读线程踢出来的 SocketException。新增 reasonOf() 把异常归成固定枚举：zero_progress / idle / connect_fail / timeout / socket_closed / http_403 / error，异常原文挪到 detail。dl.hop 与 fallback.mirror 用同一套值，两边可以直接对照。\n"
                    + "· 问题4（speed:0 又出现）：dl.progress / dl.stall 里，速度没算出来就不写 speed 字段（不再写 0），换线路时顺手清掉速度采样；「缺字段」明确表示「这次没有有效采样（刚切换镜像 / 首个采样点）」，而不是「真的 0 字节/秒」。\n"
                    + "· 顺带：排队任务在列表里显示「排队中 · x%」（原来是「等待中」）；「全部暂停」也会把排队中的一起停下，避免它被自动放出来。\n",

"v2.9.0\n"
                    + "· 问题1（测速花了约 5 秒却没有测速日志，dl.pick 只有一行「三条全 0KB/s → 选 无」）：查清了，两件事叠在一起 —— ① 采样请求发的是 Range 0-96KB，gh-proxy 这类中转对 Range 会先把上游整段拉齐再回包，4 秒窗口里三条候选一个字节都没吐，于是成绩全 0、dl.pick 写「选 无」，再退回 probeAny 又花 1.2 秒，首跳就这么白等 5 秒；② 采样只在读完之后才回写字节数和耗时，窗口一到点就读不到半截成绩，日志里只剩 0。\n"
                    + "    · 改法一：采样请求改成**普通 GET**（和真实下载同一个形态），读到 96KB 立刻断开。量到的就是下载时真实的速度，不再走中转最慢的那条 Range 路径。\n"
                    + "    · 改法二：采样边读边把字节数 / 耗时 / 首字节延迟写进共享数组（加锁），到点即使还没读完也能算出「目前为止的平均速度」，不会再有「全 0、看不出原因」。\n"
                    + "    · 改法三：新增 dl.speedtest，**每个候选镜像一条** —— host / order（在 order 里排第几）/ rank（测速第几名）/ chosen（最终是否选中）/ ok（是否读到字节）/ http（状态码，0 = 连响应头都没拿到）/ ttfb_ms（首字节延迟，-1 = 一个字节都没吐）/ kbps / bytes / ms / err / n / sample / probe_ms / flowId。「order 第一条是 ghproxy.net、凭什么选了 gh-proxy.com」现在有据可查。\n"
                    + "    · dl.pick 也补了 n_ok（真正读到字节的条数）和 probe_ms（整轮测速耗时），一行汇总 + 每候选明细互相印证。\n"
                    + "· 问题2（失败路径 flow.open.repo.end 没有 phase 细分，terrakok/Cicerone 失败 costMs:896 看不到花在哪）：失败 / 预期分支统一带 phase（network / no-release / detect / build / show）+ 已经算到的分阶段耗时（networkMs / detectMs / notesMs / indexMs）+ detail（异常短名或错误文案），成功路径仍用 buildMs / networkMs / detectMs / notesMs / indexMs / rows。\n"
                    + "    · 顺手修掉一个顺序 bug：回调里先判 data 空、后判 error，而网络失败时 data 也是 null —— 于是「请求失败」会被当成「这个仓库没有 Release」，还会把 no-res 缓存写进去（之后再打开一直显示「无资源」）。现在先判 error。\n"
                    + "· 问题3（reason「无 Release」该不该用 WARN）：不该。仓库作者没发过 Release 是用户可预期的正常结果，报警被预期分支稀释，真出问题反而看不出来。改为 INFO + result:no_release（Trace 新增 endExpected，级别固定 INFO、result 用调用方给的词），reason 仍写「无 Release」方便人读。LOG_EVENTS.md 里也写明了这是预期分支。\n"
                    + "· 顺带：dl.* 事件名全部常量化（LogEvents.DL_ADD / DL_OK / DL_FAIL / DL_PROGRESS / DL_STALL / DL_HOP / DL_RECONNECT / DL_ROUTE / DL_PICK / DL_SPEEDTEST / DL_STATE），字符串与 2.8.0 完全一致，老日志照旧能查。\n",

"v2.8.0\n"
                    + "· 问题1（72 秒的下载，前 59 秒几乎没下；hops:1 说明换镜像发生在 59 秒之后）：日志还原出的三处「等」—— ① 首跳选了 hk.gh-proxy.com，15 秒零字节（旧逻辑只看谁先回报文件大小，不比速度）；② 切换太保守：先同线路重连 3 次、每次 15 秒，于是 21 秒才换第一条（另一条任务更极端，dl.stall 96 秒还在原地重连）；③ 只有 lastByteAt 一个判据，服务器吊着吐几个字节就能一直拖。\n"
                    + "    · 改法一：新连接 10 秒零进展（这次尝试开始时的 done 和现在的 done 一样）→ 立刻换下一条镜像，不再原地重连；判据不看 lastByteAt，所以「吊着吐字节」也算零进展。\n"
                    + "    · 改法二：首跳前给前 3 条线路测速（并行 Range 0-96KB 采样，最多等 4 秒），选最快的那条，顺带把文件大小从 Content-Range 带回来；结果打一条 dl.pick（speeds / chosen / best_kbps）。\n"
                    + "    · 改法三：dl.hop 补齐 from / to / reason / elapsed_ms（reason 为 zero-progress 10s / idle / HTTP 码 / 异常）；零进展时也打一条 dl.stall（zero_progress:true），首跳卡住不再没有痕迹。\n"
                    + "· 问题3（次要）：flow.download.end 的 d 补 mode / proxy / avg_text，和 dl.ok 对齐。\n"
                    + "· 问题2（僵尸任务）本轮只做了取证，未动取消逻辑：旧任务 a42a264606 在 20:14:50 被暂停、20:14:52 又被恢复，到日志结束仍是 RUNNING 65%（线程活着、dl.stall 96 秒、原地重连 2 次），期间又新建了 850857884e 下同一个文件 —— 两个线程抢带宽，这也是 72 秒那趟慢的原因之一。取消/去重逻辑放下一版。\n",

"v2.7.0\n"
                    + "· 问题（优先）：一个下载任务最后一次 dl.* 之后 6 分钟没有任何日志，用户进下载页也没有任何任务状态日志，完全不知道它怎么了。\n"
                    + "    · 新增 dl.state：进入下载页时**每个任务一条**，记 state（running/stalled/failed/done/paused/queued/orphan/zombie）、已下/总大小/百分比、当前域名、stall_ms（多久没新字节）、下载线程名与 thread_alive、线程栈顶 4 行、连接数、同线路重连次数、tick_on（进度 ticker 还在跑吗）、traceId、flowId。正常走 INFO，卡住/失败/孤儿/僵尸走 WARN（永远落盘）。\n"
                    + "    · 顺带把三处「静默退出」补上日志：以前「没有网络」「取不到文件信息」「下载线程自己结束（未完成也没报错）」这三条路径只改状态、一个字都不记 —— 线程退出后 ticker 因为不再有 RUNNING 任务而停掉，日志里就是一片真空，正是这次 6 分钟静默的成因之一。现在这三处都会写一条 dl.state（带 why，entry=exit）。\n"
                    + "    · 诊断线程状态：Job 里记下下载线程句柄与线程名，dl.state 里能直接看出三种情况 —— 线程已退出（thread_alive:false）、卡在 socket 读（thread_stack 停在 SocketInputStream.read）、在写盘（停在 write）。\n",

"v2.6.0\n"
                    + "· 问题1（搜索 2007ms 里 2 秒完全没日志，时间花在哪不知道）：根因不是没埋点，是成功的请求只走 fetch() 里那句 DEBUG 的 net.ok，正式包根本不落盘。现在补了两条永远落盘的 net.start / net.done（带排队 wait_ms、队列长度 queued、线程数 threads、响应字节、条数、httpCode），并且 flow.search.end 的 d 里拆成四段：searchApiMs（排队+网络+解析）/ processMs（分类+打标+排序+喂列表）/ renderMs（到首帧画出来）/ probeMs（补问时刻）。照 flowId 一 grep，一条搜索的故事就齐了。\n"
                    + "· 顺带明确 probe 的归属：补问属于这次搜索（它会把「可更新 vX」打回列表，用户看到的最终结果包含它）。所以 probe.start/done 带同一个 flowId，且 flow.search.end 改到「首帧画完 + 补问收工」之后才打 —— 以前 end 先打、probe.start 后打，按 flowId 串起来是断的。用 Finish 收尾器做两件事都到才结束，没东西可补问直接记 -1，不会卡住。\n"
                    + "· 问题2（RepoSheet 225ms inflate 回归）：查清了，RepoSheet 里从来没有预 inflate/复用 —— v1.96 修的是资产行（改成代码建 View），版本行一直是每个版本 inflate 一次 item_release（8 个 View + selectableItemBackground + chevron tint），几十行叠起来就是 225ms；tiann/iDroid 也没有独立的 installed 分支（只是多一条 chip 文案），慢的是总量本身。改法：首屏同步建 3 行，其余每帧再补 3 行（帧内 postDelayed 16ms），并把「链接」胶囊底、资产行圆角底改成共享一份 Drawable；「展开全部」状态提到外层，后补的行也跟随。\n"
                    + "· 问题3（flow.open.repo.end 的 costMs 与 buildMs 差很多）：面板打开拆成四段写进 d —— indexMs（补建本地索引）、networkMs（取版本列表，0 = 缓存）、detectMs（算本机安装状态）、notesMs（更新说明摘要累计），剩下的就是 buildMs；再加 rows 表示这次建了几行。473ms vs 23ms 这种差值以后能直接归位。\n"
                    + "· 问题4（page.enter 有的页面没有 costMs）：根因是计时起点只在 onCreate 里写，从别的页面返回的 onResume 拿不到起点。现在 onStart 也记一个起点：新建页仍用 onCreate→onResume（kind=open），返回页用 onStart→onResume（kind=resume），每个页面都有 costMs，还能分清「打开慢」和「切回来慢」。\n"
                    + "· 问题5（state.install 缺 versionCode）：Detect 在同一次 getInstalledPackages 里顺带缓存 versionCode（VCMAP），state.install 新增 vc 字段；读的时候只查内存缓存，缓存没建好记 0，绝不在主线程触发 IPC。\n"
                    + "· 日志详情页：net.start / net.done / searchApiMs / processMs / renderMs / probeMs / indexMs / networkMs / detectMs / notesMs / rows / kind / vc / wait_ms / queued / threads / bytes / api / httpCode 都补了中文解释；LOG_EVENTS.md 新增「二之六」章节讲这四个问题怎么读日志。\n",

"v2.5.0\n"
                    + "· 问题1（冻帧 2862ms 却没有任何现场：stack_from:none，也没有对应的 main.msg）：查清了两个漏报原因 —— ① 看门狗以前只在「主线程有一条 Handler 消息在跑」时才抓栈，而切后台期间进程被冻结、主线程压根没在跑消息，所以永远抓不到；② 这段时间里没有消息边界，自然也不会有 main.msg，而「≥8 秒的消息」以前无条件降级成 DEBUG 的 main.suspend，正式包直接丢。\n"
                    + "    · 看门狗新增「盯帧」一路：只要 ≥260ms 没出新帧就抓一次主线程栈（stack_from=frame-gap），不再看消息边界；frame.stall 的 main 现在会带这份栈。\n"
                    + "    · frame.stall 新增 msg_in_gap（1 = 那会儿主线程在跑消息，去对 main.msg；0 = 没跑任何消息，卡顿不在消息里）和 why（人话结论）；没有现场时 note 会直接说明「不用去 main.msg 找」。\n"
                    + "    · 只有后台的 ≥8 秒消息才降级成 DEBUG；前台照样落盘并标 suspected_freeze + why。\n"
                    + "· 顺带修掉「后台的洞污染卡顿统计」：帧间隔先减掉落在后台的时长，前台部分 <300ms 的整段判定为「跨后台的洞」（进程被冻结），只计 jank.window 的 frozen，不再进 worst_ms / avg_ms / frame.stall —— 你看到的那条 worst_ms:2862、avg:21 就是这么来的。\n"
                    + "· 切回前台路径新增阶段埋点 page.resume：onResume 开始 → 数据恢复 → 发起网络/轮询 → 首帧，四段各记一个毫秒数；同时带 bg_ms（这次回来之前在后台待了多久）和 cold_ms（onCreate→onResume，判断是不是被系统回收后重建）。首帧 3 秒没来也会先落一条并标 why（白屏本身就是证据）。≥300ms 走 WARN 永远落盘，正常切回只留 INFO。\n"
                    + "· 结论口径：page.resume 里 bg_ms 很大、total_ms 很小 → 慢在后台（冻结），不是切回代码的问题；total_ms 很大就看 data_ms / kick_ms / frame_ms 哪段最大。\n",

"v2.4.0\n"
                    + "· 问题1（probe 重复上报收工）：正常收工时没撤掉 1.5 秒超时计时器，于是 probe.done 之后 EXPIRE 还会再跑一次，同一轮补问出现两条「收工」（done=2/2 hit=2 一模一样）。现在 maybeFinish() 里 removeCallbacks(EXPIRE)，EXPIRE 也先看 finished 标志，谁先收工谁置位、后到的直接返回 —— 一轮只有一条收工日志。\n"
                    + "· 问题2（ui.click 覆盖范围）：补齐首页搜索/下载列表/助手/底部导航、作者页（粉丝列表、关注列表、讨论区、资料）、关注页（条目卡片、立即检查更新）、粉丝列表用户卡片；列表条目和头像本来就走 StoreAdapter，四处共用已覆盖。LOG_EVENTS.md 新增「ui.click 的覆盖范围」表，写明哪些地方有意不埋（返回、暗区关闭、滚动、长按菜单）。\n"
                    + "· 问题3（net.fail 分不清 404 和断网）：HTTP 层改为抛 HttpError(code, msg)，net 日志新增 httpCode（真实状态码）与 kind（http/dns/timeout/net）。404 = 仓库真没有（可进无资源缓存）；httpCode=0 + kind=timeout = 网不行（绝不能缓存成无资源）。老字段 code 保留。\n"
                    + "· 问题4（作者页没有收工机制）：AuthorActivity.prefetchTags() 改走 RepoProbe（最多 6 个、并发 4、120ms 合并刷新、1.5 秒总超时），作者页现在也有 probe.start / probe.done / probe.expire，404 同样进缓存，不再只有 net.fail。\n"
                    + "· 顺带：probe.skip 的说明里补上「去重表已问过 N 条」，重复进同一作者页时能看出是跳过了而不是没干活。\n",

"v2.3.0\n"
                    + "· 崩溃被动捕获（第一批）：\n"
                    + "    · Java 崩溃：crash.<异常类名> 补上页面、traceId、flowId、开机毫秒数、可用内存、内存等级、是否低内存；堆栈与崩溃前 40 条操作面包屑保留。\n"
                    + "    · native crash / 被系统杀 / 强行停止：纯 Java 装不了 signal handler，改用「运行标记 + 5 秒心跳」——启动时若发现上次没收尾，记一条 crash.prev，带死前页面、距最后心跳多久、内存、trim 等级、上次进程号；前台死的记 ERROR，后台被回收记 WARN（避免把正常的后台回收当成闪退）。\n"
                    + "    · 真 ANR：新增 AnrWatch（主线程每秒心跳 + 独立看门狗），心跳停 ≥5 秒抓主线程栈记 crash.anr；含 nativePollOnce 直接丢弃，后台不判定，默认开启、不依赖「卡顿监测」开关。\n"
                    + "    · 被杀前状态：新增 MemWatch（ComponentCallbacks2），onTrimMemory 记 mem.trim（等级数字 + 中文含义 + 可用内存 + 当时页面，临界等级升 WARN），onLowMemory 记 mem.low（含本进程堆已用/上限）。\n"
                    + "· env.snapshot 扩到「能判断环境问题」的粒度：新增系统总/可用内存、是否低内存、省电模式、是否充电、关键权限（通知 / 安装未知应用 / 存储，1 有 0 无 -1 查不到）、开机分钟数；原有版本/机型/系统/网络/存储/屏幕/ABI 不变。\n"
                    + "· 工程约束沿用：日志异步队列（主线程只入队，队列满丢低级别）、文件轮转（256KB 一个、最多 12 个、总量 4MB）；崩溃走同步写，保证进程死前落盘。\n"
                    + "· LOG_EVENTS.md 增补「崩溃与内存：进程没机会写日志时靠什么留证据」对照表；日志详情页中文翻译已覆盖 crash.* / mem.* 及其全部字段。\n",

"v2.2.0\n"
                    + "· 问题1（traceId / flowId 语义混了）：2.1.0 里 d.traceId 在 flow 内会临时变成 flowId，同一个字段两种含义，日志里就出现「search.run 的 traceId 挂着上一个下载 flow 的 id、flow.search.start 却是新 id、end 又变回根会话」。现在语义固定：d.traceId = 根会话（本次运行永远不变），d.flowId = 这一次操作的编号，flow 外没有 flowId 字段。\n"
                    + "· 埋点顺序固定：begin() 只生成 id 不再隐式绑定线程，需要时显式 attach()；搜索改成 begin → attach → flow.search.start → search.run，保证按 flowId 搜出来第一条是 start、最后一条是 end。\n"
                    + "· 问题2（下载过程日志没带 flowId）：下载线程在 run() 开头 attach(flow.id)、finally 里 clear()，dl.pick / dl.route / dl.progress / dl.hop / dl.ok / dl.fail 现在都带同一个 flowId，能和 flow.download.end 串起来；flow.download.start 也从构造函数（主线程）挪到下载线程第一件事，th 是真实下载线程。主线程打的 dl.reconnect / fallback.retry 显式带上 flowId。\n"
                    + "· 问题3（probe.skip 占主线程）：降为 DEBUG，默认不落盘；排查时开「详细记录 + debug 包」才看得到。\n"
                    + "· 新增 log/LogExplain.java：设置 → 系统日志里每条记录后面跟一句中文（如「一次下载结束」），点开详情先给人话说明——时间 / 级别含义 / 类别含义 / 事件解释 / 页面 / 线程是否主线程 / traceId 与 flowId 分别是什么 / 每个字段的含义和单位，下面才是原始 JSON。\n"
                    + "· 日志 JSON 结构不变，只新增 d.flowId 这个可选字段（不进 flow 就没有它）。\n",

"v2.1.0\n"
                    + "· 新增「使用性日志」，目标是只看日志就能还原你点了什么、进了哪页、卡在哪一步：\n"
                    + "    · ui.click：关键按钮 / 条目的点击（带所在页面和控件文案，脱敏、超 40 字截断）；\n"
                    + "    · page.enter / page.exit：每页进入、离开，离开时带这一页停留了多少毫秒；\n"
                    + "    · state.install / state.update / state.search：本机装了哪个版本、旧版本→新版本、搜了什么词搜到几条；\n"
                    + "    · flow.search / flow.open.repo / flow.download：一次完整操作的开始和结束，结束带 flowId、耗时、ok/fail；\n"
                    + "    · fallback.mirror / fallback.retry：换镜像（从哪个域名到哪个、为什么）、断线重连续传第几次；\n"
                    + "    · env.snapshot：启动时记一条版本、机型、系统、网络类型、存储剩余。\n"
                    + "· 每个事件都带 traceId / flowId：日志里搜一个 id，就能把「点下载 → 选线路 → 换镜像 → 下完 / 失败」整条链串起来。本次运行的 traceId 见任意一条日志的 d.traceId。\n"
                    + "· 事件名全部收进 LogEvents 常量类（log/LogEvents.java），不再在代码里手写字符串；每条常量上方都写清「什么时候触发、记什么、什么级别」。\n"
                    + "· 级别按约定落位：正常流程 INFO、降级重试 WARN、彻底失败 ERROR。这六类事件不看「详细记录」开关，永远落盘 —— 关掉开关后就没有操作线索了，所以保留。\n"
                    + "· log/Logx.java 的写日志方法全部补了中文注释：谁调用、线程要求（主线程 / 后台）、是否脱敏；d 里每个 key 在调用处都有行内说明。\n"
                    + "· 新增 log/Trace.java（traceId / flowId 生成与收尾）、log/Track.java（点击、页面、状态、环境快照的快捷入口）。\n"
                    + "· 新增项目根目录文档 LOG_EVENTS.md：事件名 | 级别 | 触发时机 | 字段 | 字段含义，外加埋点位置清单和「怎么用日志还原现场」。\n"
                    + "· 日志 JSON 结构完全不变（t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d 一个没加没减），新信息只放在 d 里。\n",

"v2.0.0\n"
                    + "· 问题1（下载日志的 pg/th 对不上）：日志里每条都带 pg（当前页面）和 th（线程名）。pg 是全局「最后 resume 的 Activity」，下载跑在后台线程里，所以 dl.progress / dl.ok 会被记成 pg:\"MainActivity\" —— 按页面聚合时等于把「下载失败」算到「主页」头上。现在 dl.* 事件统一把 pg 留空（下载跟你在看哪个页面无关），其他事件不受影响。\n"
                    + "· th 用真实线程名：dl.progress 的 d.th 以前写死成 \"dl\"，现在写 Thread.currentThread().getName()（如 pool-7-thread-2）；dl.ok / dl.fail / dl.hop / dl.reconnect 也一并带上，按线程聚合时不会串味。顶层 th 字段本来就是真实线程名，没有改动。\n",

"v1.99.0\n"
                    + "· 问题1（卡住 35 秒没人管）：以前读超时是 30 秒，而且就算超时也只是抛异常等下一轮，没有任何「发现没数据就主动重连」的机制 —— 日志里 18:42:26 done:9043968 之后 8 条 dl.progress 全 speed:0，到 18:42:44 才自己缓过来，这 18 秒纯白等。现在四层兜底：\n"
                    + "    ① 读超时 30s → 15s（setReadTimeout(15000)），15 秒收不到一个字节就抛 SocketTimeoutException；\n"
                    + "    ② 每条任务记住自己开着的连接（Job.conns），主线程每 500ms 检查一次，连续 10 秒没有新字节就直接 disconnect() —— 阻塞在 in.read() 的线程会立刻抛异常，不用等超时自然到期；\n"
                    + "    ③ 被掐断后走「同线路重连 + Range 续传」：分段模式直接用 chunkDone 拼 Range: bytes=<已下>- 重新发请求，单线程模式靠 skip 跳过已在盘的字节；同一线路最多重连 3 次，才考虑换线路；\n"
                    + "    ④ 新增 dl.reconnect 日志（idle 毫秒、在飞连接数、当前域名、第几次重连），一眼看出是「被主动重连救回来」还是「真的挂了」。\n"
                    + "· 失败判定收口：runSingle/runChunks 以前每条分片线程出错都各自 fail() 一次（dl.fail 刷屏、状态先被置 ERROR，换线路和重连都没机会跑）。现在只记错误，由 run() 统一按「同线路重连 → 换线路 → 才 dl.fail」的顺序处理。\n"
                    + "· 进度日志：从 2 秒一条放宽到 5 秒一条，并且从主线程 ticker 挪到下载线程（日志里 th:\"dl\"，不再占主线程）；主线程只保留卡住判定。\n"
                    + "· 修 speed:0 时的格式 bug：以前进度消息是一条拼接串，Fmt.speed(0) 返回空字符串，于是结尾留下孤零零的 \"· \"（日志里 8 条 dl.progress 全是这样）。现在分段拼，缺哪块就不拼它。\n",

"v1.98.0\n"
                    + "· 问题2（下载过程一条日志都没有）：以前只有 dl.add / dl.route 开头那两条，下完、下挂、卡住全都没有痕迹。现在补齐四类事件，全部落在「设置 → 系统日志」里（分类：网络）：\n"
                    + "    · dl.progress：每 2 秒一条，含 done/size/pct/speed/ms（本次已耗时）/host/mode；\n"
                    + "    · dl.stall：连续 15 秒没有新字节就记一条（同一段卡住 20 秒内只记一次），带已卡秒数与当时线路；\n"
                    + "    · dl.ok：下载完成，含最终字节 done、耗时 ms、平均速度 avg（只算本次真正下的字节，断点续传不会虚高）、换线路次数 hops、最终 host/mode/proxy；这条走新的 Logx.key，不受「详细记录」开关影响，永远落盘；\n"
                    + "    · dl.fail：补上耗时、均速、进度百分比、换线路次数、最终域名；并修了两个「失败却不写日志」的漏口 —— ① 全部线路都失败只改了状态没写日志；② probe 阶段所有线路都探测失败直接返回；\n"
                    + "· 新增 dl.hop：换线路时记「第几条/共几条 · 旧域名 → 新域名」+ 已下字节、已耗时、换线路次数，403 之后到底切没切、切去哪，一条日志看明白。\n"
                    + "· 备注：dl.progress / dl.hop 属于 INFO，需要在日志页把「详细记录」打开（默认关）；dl.ok / dl.fail 不受该开关影响。\n",

"v1.97.0\n"
                    + "· 问题1（RepoSheet 打开时两次 1.5s inflate）：一次点开会走两条路进 build() —— GithubClient.releases 回来一次、Detect.async 回来一次（Detect 缓存命中时还是同步回调）。以前两条路各建一个对话框、各 inflate 一遍整块布局，日志里 1578ms + 1824ms 两条 frame.stall 就是这么来的。现在用一个「当前已经开着哪个仓库」的令牌挡住第二次：第二次只把新的安装状态推给已开着的面板（repo.dup 日志），一行布局都不碰。\n"
                    + "· 资产行不再 inflate：item_asset 里每个 AppCompatTextView 都要走一次 nativeApplyStyle + obtainStyledAttributes，一个面板几十行就是上千次，这才是 build() 里最贵的一段。新增 assetRow() 直接建 3 个 View（行容器 + 名称 + 元信息 + 按钮），id 仍用 R.id.assetName / assetMeta / assetGo，下面那段 findViewById 逻辑一个字没改。每行少一层 LinearLayout、少三次样式解析。\n"
                    + "· 新增 task.repo.build 计时（PerfWatch，≥300ms 才记）：下一次日志能直接看到 build 花了多少毫秒，不用再从 frame.stall 反推。\n",

"v1.96.0\n"
                    + "· 问题1（镜像列表混进了不代理 Release 的站点）：1.95 之前 structured() 会把 github.com/o/r/releases/download/<tag>/<file> 改写成 mirrors.tuna.tsinghua.edu.cn/github-release/o/r/<tag>/<file>。TUNA 的 github-release 只同步白名单仓库，任意仓库的 assets 一律 403/404 —— 这就是 done:17805213 卡住的那条 403。现在：\n"
                    + "    · Release 资产不再拼任何高校镜像（structured() 里那条 TUNA 分支直接删掉，只留 jsDelivr 的 raw 路线）；\n"
                    + "    · 新增 supportsRelease(url) 能力判定 + NO_RELEASE_HOST 名单（TUNA / USTC / 阿里云 / 华为云 / 腾讯云 / BFSU / 上交 / 南大 / 浙大），jsDelivr 记为 RAW_ONLY；\n"
                    + "    · candidates() 里对 Release 资产再过滤一次，不支持的站点永远不进候选；Release 资产只剩「前缀拼接型公共中转 + 直连兜底」两类。\n"
                    + "· 旧任务自动纠正：新增 Mirrors.unwrap()，把已经存进列表的 TUNA / jsDelivr 地址还原回 github.com 原始地址（LatestRelease 目录还原成 /releases/latest/download/），建 Job 时先还原再选线路 —— 那个 done=17805213 的断点任务升级后可以直接接着续传，不用重新下。\n"
                    + "· 新增 dl.pick 日志：每条下载开始时记候选线路条数、前 3 条域名顺序、是不是 Release 资产、源地址域名、续传起点。以后「文件到底是从哪个镜像下的」看这一条就够，不用猜。\n",

"v1.95.0\n"
                    + "· 问题1之一（补问 release 没有总超时）：搜索本身 3077ms 里没有一条 main.msg，说明主线程没被堵，是在等最慢的那条 releases/latest（日志里 393/385/1167/432/790ms）。RepoProbe 现在给一轮补问钉了 1.5 秒总闸：到点就清掉还没发出去的队列、把已经拿到的结果先刷给列表，不再等最慢的那条。新增 probe.start / probe.expire / probe.done 三条日志（done/total、hit、nores、未发出、耗时），一眼能看出这轮补问卡在哪。\n"
                    + "· 问题1之二（渐进返回）：结果列表仍然是搜索接口一回来就先渲染，Release 标签（「获取 v1.3.0 / 可更新」）在后面异步补齐，只 notifyDataSetChanged 一次（120ms 合并），不会重排、不会闪；现在多了 1.5 秒上限，补不齐也不会拖着列表。\n"
                    + "· 问题1之三（404 缓存落盘）：以前「这个仓库没有 Release」只记在内存里，重启 App 就忘，于是每次搜「九号调试」都要把 NinebotDebug_iOS / NinebotAllInOne 再问一遍（每个 400ms 起步）。现在 RepoVer 把结论写进 SharedPreferences（repo_ver/nores，形如 owner/repo|时间戳），启动时读回：\n"
                    + "    · 命中就直接不发请求（probe.skip 日志会写「已知无资源跳过 N」）；\n"
                    + "    · 72 小时过期：作者真发了新版本，最多三天后自动重问，不会永久误判；\n"
                    + "    · 只有 404 / Not Found / 空资产才算「无资源」，超时、限流、DNS 失败一律不缓存；\n"
                    + "    · 用户主动点开仓库且真的拿到 releases 时立刻 setNoRes(false) 纠正；\n"
                    + "    · 上限 500 条，按标记时间淘汰。\n"
                    + "· 日志页（顺手按你要求改的）：时间从 UTC 换成中国时间（磁盘里仍存 UTC，字段不变，只是显示转换）；进入页面后每秒自检一次，有新记录就插到最上面，带一个 200ms 的上方滑入 + 淡入，最多同时动 3 条；没有新记录就一个 View 都不碰；你正在往上翻旧记录时不会把你拽回顶部。\n",

"v1.94.0\n"
                    + "· 问题1（dl.route 里 auth:\"<redacted>\"）先说结论：**没有发认证头**，这是日志脱敏的误报。脱敏规则里 SECRET_KEYS 含 \"auth\"，命中就把值整个换成 <redacted>；而下载路由日志里那行是 d.put(\"auth\", false) 的布尔 false（意思是「没带认证」），于是「没带」被写成了 <redacted>，看起来正好相反。代码里 DownloadEngine 从来没有设置过 Authorization / Cookie，也没有设置全局 CookieHandler（CookieManager 只在 TokenWebActivity 的 WebView 登录里用）。\n"
                    + "· 改成不会再误报：dl.route / dl.fail 用 anon:true（匿名）+ hdrs:\"user-agent,accept,accept-encoding,connection[,range]\"（真实发出去的头的清单）+ proxy:true/false（这条地址是不是第三方中转）替代原来的 auth 字段。以后任何新增的请求头都会出现在 hdrs 里，不会再靠猜。\n"
                    + "· 请求头收口到一个方法：新增 applyDownloadHeaders()，只允许 User-Agent / Accept / Accept-Encoding / Connection（需要分段时加 Range）这四个半头，方法注释里写明为什么不能加 Authorization（Release 资产会 302 到 release-assets 的签名 URL，带 Authorization 反而 403；走 gh-proxy 更等于把 token 交给代理）。\n"
                    + "· 结构性护栏（私有仓库）：Task 新增 needAuth 字段。为 true 时 ① Mirrors.candidates 返回的线路里只保留直连、第三方中转全部剔除；② open() 里再兜一层 —— 只要目标是中转地址就直接抛错，绝不把认证请求发出去。当前公开下载全部 needAuth=false，行为不变。\n",

"v1.93.0\n"
                    + "· 问题1（RepoSheet 打开时在主线程算 Detect）：日志里两条 413ms / 292ms 的栈都是 RepoSheet 资产行里那个 Detect.of（每行资产都算一遍，遍历全机应用 + 拆词匹配）。现在：① 头部那次 Detect 挪到后台 detect-async 线程（单线程，避免连点几个仓库把 CPU 打满），算完用 Handler 回主线程再建面板；② 新增 Detect.of 结果缓存（键 = 仓库 + 远端 tag + 绑定包名 + 应用清单时间戳，装/卸应用自动失效），同一仓库点开、网络回来、再次打开都直接命中；③ 资产行不再逐行重算 —— 同一个仓库本机装的是什么版本跟哪一行资产无关，直接用头部那一次的结果。\n",

"v1.92.0\n"
                    + "· 问题1（GPU 绘制积压）：日志里 HardwareRenderer.nSyncAndDrawFrame 卡 267ms，是主线程等 RenderThread 画完 —— 渲染线程在排队。原因是列表行用的是「玻璃」三层半透明背景（描边 + 三段 alpha 0xE8~0xF7 渐变 + 内描边），图标底座又是一层「渐变 + 白色流光 + 1dp 白描边」三层，一屏十几行 × 每行六七层 alpha 叠加，GPU 逐像素混合直接堆住。现在列表行换成单层不透明圆角（Ui.cardFlat），图标底座换成单层不透明双色渐变（Ui.gradientFlat），每行混合次数从 6~7 次降到 1 次。\n"
                    + "· 绑定期不再重建 display list：右侧按钮（文本+颜色+字重+底）和分类标签（文本+颜色+底）改成「样式 id 比对，没变就一个属性都不碰」；图标底色也按颜色 key 判断，颜色没变不重设 background。以前每次复用一个行就要 setText/setTextColor/setBackground 一遍，等于这一行每次滚动都重建一次 display list。\n"
                    + "· 复查结论（没改的部分）：列表行本身没有阴影 / elevation / clipToOutline；隐藏的超长文本（空描述、搜索页的分类标签）本来就是 GONE，不参与绘制；进场动画只在首屏前 6 条播一次，滚动复用不再播。\n",

"v1.91.0\n"
                    + "· 问题2（滚动中重新测量文本宽度）：item 里的标题 / 副标题改成固定 1 行（android:lines=\"1\"），描述固定 2 行（minLines=maxLines=2），三个都关掉 includeFontPadding，高度不再随内容变化，滚动时 RecyclerView 不需要再逐行 onMeasure；描述再加 breakStrategy=\"simple\" + hyphenationFrequency=\"none\"，关掉 Android 10+ 默认的高质量断行（中文两行没必要，但它很贵）。\n"
                    + "· 问题1的复查：StoreAdapter 里所有内容 setText 已统一走 set()（内容相同就不设）+ clip()（标题 48 / 副标题 96 / 描述 110 字）；同时发现第二个没截断的位置 —— SuggestPopup 的搜索建议行还在 setText(r.desc) 全量描述，已一并截到 110 字。\n",

"v1.90.0\n"
                    + "· 问题1（搜索结果渲染太重）：搜索结果以前是「每帧 10 条一直喂到全部」，50 条结果全都会进列表；一屏几十行 × 每行 4 个 TextView，绘制期就是十几层 drawChild + 上百次 nDrawText，日志里 2130ms 的 frame.stall / jank.window worst 2130ms 就出在搜索结果铺开后的首帧。现在首屏封顶 24 条（分两帧各 12 条插入），滑到底部前 4 条再补一页，不再一次性把全部结果塞进 RecyclerView。\n"
                    + "· 文本截断：仓库描述最多 110 字（两行省略）、标题 48 字、副标题 96 字。TextView 的排版成本和字符数成正比，maxLines 只是「画几行」，LineBreaker 仍会把整段算完 —— 描述动辄上千字，几十行一起量就是几百毫秒。\n"
                    + "· 绑定去重：所有 setText 前先比内容，一样就不设。setText 会触发 checkForRelayout → makeNewLayout，复用时等于白排一次版（上一版日志里 StoreAdapter.onBindViewHolder 那条 489ms 就是 setText 引起的 relayout）。\n"
                    + "· 行布局压平：item_repo 从「竖直 LinearLayout > 水平 LinearLayout > 竖直 LinearLayout > TextView」四层改成一层 RelativeLayout（没有引 ConstraintLayout，gradle 离线缓存里没有这个依赖），每行绘制少两层容器。\n"
                    + "· 顺手修：结果数以前读 items.size()，而排序后 items 会被清空重喂，会显示「共 0 个结果」，现在改成完整结果集 FULL.size()。\n",

"v1.89.0\n"
                    + "· 新增「单线程下载（排障）」开关（设置 → 下载 · 提醒 · 关注 最后一行）。打开后强制一条连接、不带 Range 的普通 GET 下载，用来验证「所有分片在 done:0 就 403」到底是并发分片特有，还是这个链接本身就不让下。\n"
                    + "· 单线程模式有自己的下载实现（fetchSingle）：不按段、从 t.done 处继续、断点续传遇到服务器返回整包时会先跳过已写字节；探测文件信息时也不带 Range。\n"
                    + "· 排障日志：单线程模式下一次下载会写一条 dl.route（mode/threads/ranged/size/host/ua/auth）；dl.fail 里补了 mode、auth（是否带 Authorization，公开资产恒为 false）、ua 三个字段，方便对照 403 现场。字段只增不改，老日志解析不受影响。\n",

"v1.88.0\n"
                    + "· 问题3（逐包 IPC 换成批量缓存）：Detect.known 以前每次都 getPackageInfo(pkg) —— 跨进程调用，排序比较器 / 绑定 / 角标里一旦走到就是几十次 IPC（日志里 661/687ms 那条）。现在用 getInstalledPackages(0) 一次拿全量建「包名 → 版本」Map，60 秒 TTL，并注册安装/卸载/更新/变更广播让它立即失效（同时清应用清单缓存），比较器、绑定、排序里不再有逐包 IPC；只有在缓存建失败（异常）时才退回一次单包查询，避免把「装了」误判成「没装」。\n"
                    + "· 问题4（角标刷新不再触发全量重排）：paintMsgDot 以前只要面板开着就 panel.rebuild() → buildFollow() → 全量检测 + 排序，点一下消息角标就整页重排。现在只画角标；新增 HomePanel.refreshIfChanged()，只用关注数据本身的签名（不含 Detect、不排序）判断要不要重建，数据没变就什么都不做。真正发现新版本（UpdateWatch 回调）时才走轻量刷新。\n"
                    + "· 这两项仍然只动 Detect / HomePanel / MainActivity 内部，日志字段和埋点没变，仍无新增依赖。\n",

"v1.87.0\n"
                    + "· 问题1（排序比较器里做重活）：关注列表排序以前在 Comparator 里直接调 canUp() → Detect.of()，一次排序要比 O(n log n) 次，每次都走 getPackageInfo（跨进程）和 Detect.norm（正则编译），日志里量到单条主线程消息 661ms / 687ms，这就是「点一下角标就卡半秒」的真凶。现在改成先把每一项检测一次（存进行对象：isIOS / Detect.Result / up），排序只比较字段，compare 里不再有任何检测或 IPC。首次构建列表少一半检测（以前排序算一遍、铺行又算一遍）。\n"
                    + "· 问题2（同一调用链上的第二个热点）：Detect.norm 以前用 String.replaceAll 过滤字符，而 String.replaceAll 每次都会重新 Pattern.compile；检测要对「全机应用 × 每个仓库」归一化名字，一次点击就能编译上千个正则。现在改成手写字符过滤（零正则）+ 结果缓存，stripSuffix / tokens 的正则也预编译成 static final Pattern。\n"
                    + "· 这两项都只动 HomePanel / Detect 内部，日志字段、埋点位置、界面结构都没变。\n",

"v1.86.0\n"
                    + "· 问题1：PerfWatch 彻底不再在主线程抓栈。帧回调只数字，一条栈都不抓；改由 perf-watchdog 线程每 60ms 看一次「主线程这条消息跑了多久」，超过 120ms 才抓一次栈（两次之间至少隔 120ms），主线程空闲时完全不抓。frame.stall / main.msg / anr.suspect 三处共用这份栈，字段仍是 main + stack_from（现在只会是 watchdog 或 none）。\n"
                    + "· 问题2：新增主线程消息耗时（Looper.setMessageLogging）。单条消息 ≥200ms 记 main.msg，带 Handler / what 摘要和看门狗抓到的堆栈，能直接看出是哪个 Handler 的哪条消息把主线程堵了；≥8s 的标 suspected_freeze（进程被系统冻结），不再误报 ANR。\n"
                    + "· 问题3：搜索补问改成批量探测。并发上限 4（以前 6 个一起发、每个 404 还要再补一个请求），结果 120ms 内合并成一次刷新（以前是 5 个回调刷 5 次），404 当正常结果记账不再重复问；搜索结果改成每帧 10 条分批插入（以前首帧一次绑 50 行，日志里那次 1615ms 就发生在这）。\n",

"v1.85.0\n"
                    + "· 修日志里两个「看了也定位不到」的问题（都是上一版日志系统自己的 bug，不是软件功能 bug）：\n"
                    + "  ① frame.stall 里的堆栈以前是在帧回调里抓的，抓到的永远是 Choreographer 自己（第一份诊断包里三条 frame.stall 全是这个），完全没有定位价值。现在改成卡顿期间由看门狗线程抓主线程堆栈（每 200ms 判一次），帧回来时连同这次卡顿一起写出去，并且标注 stack_from=watchdog。\n"
                    + "  ② 后台被系统冻结会误报 anr.suspect（第一份包里那条「主线程 13325ms 没有响应」就是用户点分享、系统盖了一层时产生的假警报）。现在只在软件处于前台时才判 ANR，退到后台立即清空堆栈采样。\n"
                    + "· 启动卡顿：分类行 / 趋势条 / 下拉刷新 / 推荐列表改成下一帧再建，第一帧先出画面（日志实测启动瞬间有过 766ms、600ms 的单帧卡顿，这几段都在这条路径上）。\n"
                    + "· 搜索提速：已经确认「作者没传安装包」的仓库不再重复请求（每个 404 要发两个请求、400~800ms），重复搜索不再白等。\n"
                    + "· 长任务日志改名 task.xxx，并注明「耗时」只代表这段代码用了多久（可能是等网络），不再和「卡了 UI」混为一谈。\n",

"v1.84.0\n"
                    + "· 新增一套完整的系统日志（设置 →「系统日志 · 崩溃 / 卡顿 / 操作记录」）：分崩溃 / 性能 / 用户操作 / 网络四类，JSON Lines 结构化，一行一条，每条自动带 UTC 时间、App 版本、versionCode、session ID、线程和当前页面。\n"
                    + "· 崩溃自动捕获：装成默认 UncaughtExceptionHandler，同步落盘（不排队，进程被杀也留得下），除堆栈外还带内存、ABI 和最近 40 条操作面包屑，能还原「崩溃前用户点了什么」。\n"
                    + "· 卡顿检测：主线程 Choreographer 量每帧耗时，>32ms 记慢帧、>700ms 立即记 frame.stall（附主线程堆栈）；5 秒窗口内慢帧超 20% 记 jank.window；另有 1 秒心跳，超 5 秒不回来记 anr.suspect。页面打开超过 400ms 记 page.open。\n"
                    + "· 级别严格：生产只落 WARN / ERROR，DEBUG 只在 debug 包且开了「详细记录」才输出；操作日志默认只进内存面包屑，不占存储、不泄露隐私。\n"
                    + "· 统一脱敏：手机号 138****1234、邮箱 w***@x.com、token / 密码 / cookie / authorization 整值替换为 <redacted>，URL 只记域名和路径、query 全丢。\n"
                    + "· 本地轮转：单文件 256KB 滚动，最多 12 个、只留 3 天、总量 4MB，超了自动删最旧；日志页可看最近 40 条（点开看完整 JSON）、复制最近记录、清空。\n"
                    + "· 上报：不自动联网，点「生成诊断包」把日志 + 设备摘要 + 汇总打成 zip 直接分享给作者；以后要接服务端，实现 Logx.Uploader 一行注册即可，其它代码不用改。\n",

"v1.83.0\n"
                    + "· 修「作者根本没传安装包的仓库也被写成已装 v0.30.1」：以前「应用名和仓库名完全一致」就算确认已安装，搜 ipabox 时那几个 iOS / macOS 仓库（IPABOX、ninetodev/ipabox、SunilKumarThuppa/ipaBox）名字正好都叫 ipabox，于是一个个都被写成「已装 v0.30.1」。现在只有「实证」才算已安装——包名来自安装包清单、本地索引（仓库源码里的 applicationId）或你手动指定；单纯名字像的一律不算。\n"
                    + "· 新增「无资源」识别：作者没有发布 Release、或发布了但没传任何可下载文件时，卡片直接标「无资源 / 看主页」，副标题写「暂无安装包」，不再假装在跟进本机版本。\n"
                    + "· 「无资源」的卡片点一下直接进作者主页浮窗（版本列表、作者简介、关注入口都在），不再点进一个空的资源面板。\n"
                    + "· 无资源判定只认「这个仓库没有可下载的安装包」这个明确结果，限流、断网这类失败不会被误标成无资源。\n"
                    + "· 性能：安装状态检测改成「清单没扫好就先返回空、后台扫」，不再在列表滚动时同步扫一遍全机应用；商店列表补建索引时每个仓库只试一次，多个回调合并成一次刷新。\n",

"v1.82.0\n"
                    + "· 修「我的关注顶部没有统计」：以前有个「内容没变就不重绘」的短路，装在手机上的应用变了、索引建好了，但签名没变，于是直接返回，顶部那行「已安装 / 可更新 / 可下载」一直是旧值甚至一直是 0。现在统计每轮都重算，签名里也带上了本机版本和索引状态，装完/卸载完回来立刻变。\n"
                    + "· 顶部统计重排：第一行大字显示「已安装 N · 可更新 N · 可下载 N」（绿色/蓝色/灰三色，数字加粗，本地包待更新时后面括号注明），第二行才是账号、关注数、自动检查间隔和作者动态摘要；字号从 10sp 提到 11.5sp，一眼能看清。\n"
                    + "· 没有关注时顶部给明确引导，不再是一片空白。\n",

"v1.81.0\n"
                    + "· 换思路：像应用商店那样判断「装没装、要不要更新」——新增本地索引表，记录每个仓库对应哪个真实包名（penguin-store / F-Droid 客户端的做法），再拿这个包名去系统 PackageManager 查本机版本，和作者最新 Release 的 tag 比，得出「已安装 / 可更新 / 可下载」。\n"
                    + "· 索引是动态生成的，不依赖任何静态清单：① 下载或安装过这个仓库的安装包 → 直接读 APK 清单里的 packageName；② 没下过 → 去仓库源码里读 applicationId / namespace / AndroidManifest 的 package（raw.githubusercontent.com，不消耗 GitHub 接口额度，通常 1～3 个请求）；③ 手动指定过的包名优先级最高，自动结果不会覆盖。\n"
                    + "· 有了索引就彻底按包名判定：索引里有这个仓库、系统里查不到这个包 → 就是「可下载」；查到了 → 比版本，比作者最新版旧就是「可更新」，版本相同显示「已安装 vX」。不再靠名字像不像去猜，所以不会再把没装的写成已装。\n"
                    + "· 索引会自动补建：进「我的关注」时批量补（一次最多 8 个，有总预算），打开某个资源面板、浏览商店列表前几行时也会顺手补一个；建好后卡片自己刷新。\n"
                    + "· 补权限声明：QUERY_ALL_PACKAGES（Android 11+ 查别的包必需）+ 桌面 LAUNCHER 的 queries 双保险，再补 READ_EXTERNAL_STORAGE / READ_MEDIA_IMAGES，好把系统「下载」目录里的安装包也纳入比对。\n"
                    + "· 更新提醒也按索引来：只有「确实装在手机上、且作者发了更高版本」才提醒「可更新」，名字有点像的一律不提醒。\n"
                    + "· 「我的关注」长按顶部统计的诊断小窗里新增一行「本地索引 N 条」，并会写明「索引里没有这个仓库的包名」还是「索引包名 xxx，系统里没装」，一眼能分清是没索引还是真没装。\n",

"v1.80.0\n"
                    + "· 搜出来的列表不再出现「一串一模一样的版本号」：以前那串号码其实是「本机某个应用」的版本被错认成每个仓库的版本。这一版起，只有拿到真凭实据才写「已安装」——安装包里的真实包名 + 系统已安装列表里的版本号；其余一律按「可下载」处理。\n"
                    + "· 判定统一成三种标签：已安装 vX（且已是最新）／可更新（作者最新版比本机高）／可下载；本地只下过安装包但没装的，作者发新版也标「可更新」，副行写「本地包 vX → vY」。\n"
                    + "· 修「明明下载安装了，我的关注还显示可下载」：根因是下载任务里没记仓库名，走镜像/加速之后链接里已经没有 github.com/owner/repo，反推失败 → 包名没记下来 → 之后永远认不出。现在下载任务在创建时就直接记下 owner/repo，下载完整立刻读出安装包包名回填，不再靠链接反推。\n"
                    + "· 补一道兜底：如果文件名和仓库名对不上（Jiuzhou-v6.10.14.apk ↔ NinebotDebug），会读安装包里的「应用名」去和关注项比对，同一个名字/包含关系的自动绑定一次，绑定后按包名精确比版本。\n"
                    + "· 搜索/商店里「没关注但下载过」的仓库也能认：直接扫描下载目录里的安装包，读出真实包名，再去系统已安装列表里查版本。\n"
                    + "· 名字像一半（可信度 60～89）的结果不再写「已安装」，关注列表里改显示「本机疑似有同类应用 vX · 长按可指定」，点进去仍然正常打开资源页。\n",

"v1.79.0\n"
                    + "· 把「本机装没装」这块识别代码整片重写（只改这一块），彻底解决「明明没装却显示已装」。上一版还留着一个大漏洞：包名里出现仓库名的某个关键词、且这个词 6 个字以上，就直接算「已装」——九号出行包名 cn.ninebot.ninebot 里有 ninebot，于是 NinebotDebug-iOS、NinebotAllInOne、NinebotDebug_iOS 三个 iOS 移植工程全被认成它（都显示已装 v6.10.14）。\n"
                    + "· 新规则只认硬信号：① 应用名与仓库名完全一致；② 只是多一个已知后缀（Ninebot ↔ NinebotDebug，且后缀只能是 debug/release/beta/for/android… 这些词，拼不干净就不认）；③ 包名某一段就是仓库名（moe.shizuku.privileged.api ↔ Shizuku）；④ 包名某一段是仓库名去掉后缀后的主干；⑤ 应用名命中全部关键词或过半关键词（至少两个词）。其余一律判「本机未匹配」。\n"
                    + "· iOS / Swift 工程不再参与安卓匹配：名字里有独立的 ios（NinebotDebug-iOS、NinebotDebug_iOS）、或描述里写着 SwiftUI / Xcode / iOS 移植 / iOS App 的，直接不判已装——这类工程安卓上根本装不了，写「已装」一定是错的。\n"
                    + "· 删掉「包名包含关键词就加分」和「版本一致就认定」这两条：包名只在整段相等时才算，版本只用来加分和挑候选，不再单独作为「已装」的依据；阈值提高到 60 分，可信度 ≥90 才算百分百确定。\n"
                    + "· 名字比较也不再瞎近似：互相包含要求双方 ≥6 字且长的一边不超过短的 3 倍，相似度要求 ≥0.88 且两边 ≥7 字、长度差 ≤2；平台词（github / google / android / telegram / chrome …）出现在应用名里时只允许全等。\n"
                    + "· 「我的关注」长按顶部统计的识别诊断换成小窗，逐条写清「匹配到哪个包、为什么、可信度多少」；里面新增「清掉误记的包名并重扫」——老版本可能把不相干的应用记到某个仓库头上，点一下清掉重新认。\n",

"v1.78.0\n"
                    + "· 修「搜索完所有资源都显示已装 v1.2891」：根因是上一版的宽匹配——应用名和仓库名互为前缀、或一句话里包含对方 4 个字以上，就直接算同一个应用。于是搜 github，GitHubDaily、github-chinese、GitHub520、github-mcp-server 全被认成本机那个 GitHub 应用（1.2891），明明没装也写「已装」。\n"
                    + "· 识别改成「必须有一个硬信号才算已装」：应用名全等；或仓库名只比应用名多一个已知后缀（debug / release / beta / lite / pro…）；或包名以仓库名结尾、包含仓库名；或名字里命中全部关键词/过半关键词（至少两个词）；或版本完全一致再加一个专有词。只有一个大众词重合、只是「名字有点像」的，一律不认。\n"
                    + "· 平台词单独隔离：github / gitlab / google / android / telegram / chrome / wechat 这类名字本身不指向某个应用，出现在应用名里时只允许「全等」才算命中，不再当成「长得像」。\n"
                    + "· 前缀/包含/相似度都收紧了：短的那个必须够长（5～6 字以上），长短差不超过 4 个字，相似度要 0.82 以上才算「高度相似」，0.72 那种只作参考、必须配合别的信号。\n"
                    + "· 卡片右侧直接给作者最新版本号：没装的显示「下载 v1.3.0 / 获取 v1.3.0」，装旧版的显示绿色「可更新」，装的是最新版才显示「已装 vX」。搜索结果出来后会自动给前 6 个像软件的仓库补问一次最新 Release（带缓存，3 分钟同一仓库只问一次），不用点进去才知道作者发到第几版。\n"
                    + "· 作者主页的「TA 的 GitHub 主页」不再跳转：点一下就在当前页面弹一张小窗（和讨论区同一个样式：底部浮起圆角卡、顶部作者头像 + @名字、点外面关闭），里面直接嵌 GitHub 主页，站内看完就关；底部留了「复制主页链接 / 浏览器打开」两个备用入口。\n"
                    + "· 设置里的「更新内容 / 更新日志」换成同款小窗：不再是系统白框 AlertDialog，改成玻璃卡 + 把手 + 内部滚动 + 「知道了」，历史版本再长也不顶出屏幕。\n",

"v1.77.0\n"
                    + "· 弹窗统一重做：以前「复制 / 打开链接」、长按菜单、手动指定应用、清空消息这些还是系统 AlertDialog（白底黑字直角），现在全部改成主题玻璃卡：底部浮起、圆角、把手、序号胶囊、右侧箭头、内部可滚动，高度不超过屏幕 80%，深色模式跟着变。\n"
                    + "· 作者主页改成「和讨论区一样的浮窗」：从资源面板点作者，底部浮起一张圆角玻璃卡（高度 90%、点外面关闭、退出一层回到资源面板），全程留在软件里，不跳任何浏览器、也不整页翻过去。\n"
                    + "· 消息页会自己活起来：停在消息页时每 8 秒自检一次，到点就跑一轮「版本 + 作者动态」，讨论区/issue 有人说话也会抓；新到的消息带绿色「新消息」标签插到列表顶，并弹出「收到 N 条新消息」，不需要退出再进。\n"
                    + "· 读与未读的规则改了：以前一进消息页就把全部标成已读，所以永远看不到「新消息」标签。现在改成「离开页面才算读」，进来时能看清哪几条是新的；顶部还会写「新 N 条」。\n"
                    + "· 交流消息认得出是谁说的：讨论区/issue 的消息带头像、昵称，仓库作者本人发言会标「· 作者」，点进去看原帖。\n"
                    + "· 「我的关注」按 GitHub 账号分家：登录 A 账号只看到 A 关注的那批，换 B 账号自动换成 B 的，退出登录列表清空（数据按账号留在本机，重新登录同一个账号就回来）。关注页顶部直接写「跟随账号 @xxx / 未登录 · 关注仅存本机」。升级时老关注会自动搬到当前登录的账号下，不会凭空消失。\n"
                    + "· 顺畅度：作者页列表改为固定尺寸不再反复测量；应用识别结果缓存 45 秒、列表扫完才刷新一次（错开一帧，避免布局冲突）；限流闸门与接口缓存继续生效，滚动和翻页不再卡在等接口。\n",

"v1.76.0\n"
                    + "· 本机已装识别重做（对着 1.63 那版能认出来的写法复刻并加强）：以前要求「仓库名和用名/包名高度一致」才认，NinebotDebug ↔ 九号调试、Shizuku ↔ moe.shizuku.privileged.api 这种真实情况一律判成「本机未找到」。现在多路打分取最高分：应用名全等/前缀/包含/编辑距离相似度；包名全等/结尾/包含仓库名/包含任一关键词/按点分段命中；作者名+仓库名整体串命中；再叠加版本完全一致 +20、同主次版本 +10。命中阈值从 55 降到 48，认出来的概率大幅提高。\n"
                    + "· 扫包从一路变三路（和 1.63 的做法一致）：PackageManager 全量 + 桌面 LAUNCHER 意图兜底 + root 深度。部分 ROM 会无视 QUERY_ALL_PACKAGES，只给声明过 queries 的应用，所以清单里补了 MAIN/LAUNCHER 的 queries 声明，双保险。\n"
                    + "· 修一个会让识别直接失效的老毛病：早期关注记录只有 fullName、没有 name，识别时 key 为空就直接判「没装」。现在会用关注记录里的名字补上再比。\n"
                    + "· 关注页主动说明扫描情况：没认出来时副行写「已扫描 N 个应用（第三方 M）」，能立刻分清是「确实没装」还是「扫不到」；提示「认不出可长按指定」，手动指定一次以后就按包名精确比版本。\n"
                    + "· 作者主页的仓库卡片也能显示「可更新」：进页面时给前 6 个像软件的仓库补问一次最新发布版本（带缓存，同一仓库 3 分钟只问一次），拿到 tag 后卡片自动从「下载」变成「可更新 vX→vY」。\n"
                    + "· 商店/作者列表在应用清单还没扫完时，扫完会自动刷新一次，不再一直显示「下载」。\n",

"v1.75.0\n"
                    + "· 修「明明有网却总提示接口限流」：真正的元凶有三个，全部改掉——① 以前一次逻辑调用会同时向官方接口和备用接口各发一次请求，匿名额度（每小时 60 次）被双倍烧掉；现在登录了就只走官方一条，没登录才并发备用。② 接口结果现在有分层缓存（搜索 10 分钟、发布 3 分钟、用户 30 分钟、动态 2 分钟），作者页、资源面板、关注页来回进出基本不再打网络。③ 同一个接口被两个页面同时问时，后来的直接等前一个的结果，不再重复扣额度。\n"
                    + "· 把「假限流」分离出来：以前任何一条镜像线路返回 403 都被当成「GitHub 限流」，直接把整个软件锁 5 分钟；现在只有官方接口明确返回 rate limit 或带 X-RateLimit-Reset 才判定限流，镜像自己的 403 只算这条线路失败，立刻换下一条。\n"
                    + "· 真的被限流时不再只弹红字：能拿到上一次的同类数据就静默顶上（推荐位继续用上一批、作者页继续显示上次的内容），并提示「N 分钟后自动恢复；设置里填 Token 可提到 5000 次/小时」。\n"
                    + "· 搜索进作者页、再点开资源面板这条链路，现在和「我的关注」共用同一套识别：资源卡片直接写「本机 v1.2.1 → 可更新」「已最新」「本机更高」「本机未装」，不用退出去看关注页；识别还没扫完时会后台补扫，扫完当场把这几行刷新，不用重开面板。\n"
                    + "· 下载前先问一句：点了下载弹「软件内下载（多线程+镜像加速）/ 用浏览器下载 / 复制下载链接」三选一，需要登录或网盘类的链接可以丢给系统浏览器或 IDM，不再被硬拽进软件内。粘贴直链下载同样会问。\n"
                    + "· 修下载一定失败的那个 ENOENT：多线路探测时临时任务没带文件路径，探测成功又把空路径盖回正式任务，于是写文件时变成「打开空路径」直接报 open failed: ENOENT (No such file or directory)。现在探测继承原任务目录、探测没算出文件名就不覆盖，写盘前统一确保父目录存在，缺目录会先建出来。\n"
                    + "· 修「Wi-Fi 下整网卡、下载还慢」：线程数按网络类型封顶——Wi-Fi 最多 8 路、移动网络最多 5 路（设置里填 16 也只用到上限），大文件再各加 1~2 路；不再出现 16 线程互相抢带宽、把整个网络拖死的情况。\n"
                    + "· 断网不再报「所有线路都连不上」：检测到没网会明确写「没有网络：连上网络后会自动继续」并暂停任务，网络回来自动接着下；线路全失败时才提示「镜像 404 或超时」。\n"
                    + "· 下载失败的错误行不再出现「失败 · : xxx」这种空来源冒号。\n",

"v1.74.0\n"
                    + "· 关注页的「可更新」彻底接上了：检查时先比「本机已安装版本 vs 作者最新版本」，本机低就标绿色「可更新 v1.2.1→v1.3.0」，副行写「本机偏旧」；一致写「已是最新」，本机更高写「本机较新」。\n"
                    + "· 关注时没记到 tag、或自动检查还没跑过的关注，进页面会主动补问一次作者最新版本并就地刷新，不再因为「作者版本未知」而只能显示可下载。\n"
                    + "· 资源面板和我的关注现在共用同一条识别结果：面板里显示「本机已装 vX」的，关注页也一定认得出、并按同一条版本比出可更新，不会再出现「面板说装了、关注页说未找到」。\n"
                    + "· 下载加速新增结构化国内镜像：清华 TUNA 的 github-release 镜像（热门仓库同步过就是教育网满速）、jsDelivr CDN 镜像（raw 文件）。和原来 12 条公共中转叠加成三层：国内镜像 → 公共中转 → 直连，谁快走谁，404 自动跳过并临时拉黑该源。\n"
                    + "· 说明一句实话：阿里云没有 GitHub Release 镜像（它的镜像站只有 Linux 发行版、pypi 之类），所以没有硬塞一个 404 地址进去；真正能提速的是清华 TUNA + jsDelivr，另外保留 12 条公共中转兜底。\n",

"v1.73.0\n"
                    + "· 「我的关注」真正认得出本机安装的应用：仓库名 ↔ 应用名/包名做多路匹配（全等、前缀、包含、CamelCase 拆词全中），再加作者名进包名、主次版本一致等加分项，还会去重分身包；Shizuku（包名 moe.shizuku.privileged.api）、CarWithin（com.xmz28.carwithin）这类名字对不上的现在也能认出来。\n"
                    + "· 认不准时不再是「本机未找到」一了百了：分数≥55 先按候选算已安装，仍然认不出可以长按那一条「手动指定本机已安装的应用」，绑定一次永久精确。\n"
                    + "· 版本比较后的状态改成直说：本机版本低于作者最新 → 绿色「可更新 v13.5.0→v13.6.0」；一致 → 「已是最新」；本机更高 → 「本机较新」；没装 → 「可下载」。首页关注卡片、消息提醒同步用这套判断。\n"
                    + "· 新增「本地安装包」判断：本机没装、但下载目录里存着旧版 .apk / .apks / .xapk / .zip 时，作者发新版照样标橙色「本地包可更新」，并从文件名认出包内版本（Shizuku-v13.5.0.apk → 13.5.0）。\n"
                    + "· 顶部统计多了「本地包待更新 N」，检查完成的提示也按新口径报数。\n"
                    + "· 扫包改到后台线程：列表不再在主线程全量读应用，冷启动进关注页不卡；没扫完时显示「正在识别本机已安装应用…」而不是误报未安装。\n"
                    + "· 长按顶部统计行可看「本机识别诊断」：扫到多少应用、每个关注匹配到哪个包（含可信度与匹配理由）、版本比较结果、本地包版本；诊断框里能一键重新扫描。\n",

"v1.72.0\n"
                    + "· GitHub 加速不再是空壳：线路从 3 条扩到 12 条（含香港节点、CDN 节点、背靠不同出口的公共代理），真的去拉 128KB 计时排序，不是只看连不连得上。\n"
                    + "· 加速链路三处硬伤一起修：① 只对「文件类地址」走中转，api.github.com 和 github.com 网页一律直连（以前把接口也塞进 release 代理，返回 HTML/404，越加速越慢）；② 接口改为「官方 + 备用接口」同时发车，谁先给出合法 JSON 用谁；③ 下载前不再一条条串行探测，多线路并行抢答，最慢 9 秒一定出结果。\n"
                    + "· 启动时后台预热一次测速，点下载时排序已经算好，不用再干等 3 秒；线路挂了按指数退避拉黑（30 分钟起，最长 2 小时），下次自动跳过；大文件按体积自动加开到 8 路，单段不小于 1MB。\n"
                    + "· root 自动检测重做：`su -c id` 三重确认（输出 uid=0 才算），顺带识别 Magisk / KernelSU / APatch / 第三方 su，以及 Zygisk / LSPosed；启动即静默复查，已授权不会再弹框。\n"
                    + "· 设备信息从 12 项扩到 90+ 项，分系统 / 处理器 / 内存存储 / 分区 / 屏幕 / 电池 / 网络 / Root 与框架 / 安全 / 传感器 / 软件 11 组；拿到 root 后用一次 su 批量读 Magisk 版本与模块、内核参数、分区表、android_id、序列号、SELinux、挂载等，root 独有的行标成主题色，长按整份复制。\n"
                    + "· 修「随机推荐只显示 3 个、下面文字却说更多」：根因是列表被写死了固定尺寸，数据从 3 条变多时不再重新测量。「换一批」的骨架、补量、分批插入都改过了，并且上限明确为 10 个；下方文案一律以「页面上真正摆出来多少条」为准，不再出现数字比内容多。\n"
                    + "· 修「交流消息看不到是谁发的」：首轮抓取以前只记时间点、什么都不写，消息页永远空着；现在首次会回填最近 4 条，昵称缺失时用仓库主人兜底，仓库主人亲自发言会标「· 作者」，消息页和首页都显示头像、昵称、时间。\n"
                    + "· 作者主页的讨论区不再跳 GitHub 网页：点开就是软件内的论坛窗口——话题列表（编号 / 标题 / 进行中或已关闭 / 回复数 / 最后活跃 / 正文摘要）、点进去是聊天式楼层（自己发的靠右、主题色气泡，别人靠左），底部可以直接盖楼，右上角还能发起新话题，全程不用离开软件。\n"
                    + "· 界面整套重做：6 套内置主题（极光蓝 / 霓虹紫 / 熔岩橙 / 极夜青 / 樱雾粉 / 松林绿），切换后背景极光、玻璃卡、按钮渐变、选中胶囊、强调色一起换；背景换成会缓慢流动的自绘极光（三团光斑漂移 + 一条斜向高光），页面不可见时自动停止，关掉动效只画一帧静态图。\n"
                    + "· 12 个页面图标全部重画（下载 / 搜索 / 我的 / 收藏 / 消息 / 仓库 / 设置 / 链接 / 展开 / 关闭 / 新增 / 返回 / 勾选），统一 24dp 圆头线条加高光细节；启动图、首页插画、助手形象也都换成 AI 重新生成的一版，关于页加了新图标。\n"
                    + "· 新增动效：弹窗弹性出场、列表逐条错峰、骨架呼吸、消息左右滑入、载入图标旋转；切主题时用一层柔光遮住界面重建的闪动。\n"
                    + "· 机器人改名：界面上的「GitHub 机器人」和混着用的「Copilot」统一成「迅灵（XunLing）」，编码代理叫「迅灵编码代理」，issue 署名「由迅灵（XunLing）创建」。只有确实属于 GitHub 官方产品的名字（Copilot 订阅 / 仓库 Copilot 开关 / copilot-swe-agent[bot] 账号）保留原名，否则功能会真的失效。\n",
"v1.71.0\n"
                    + "· 消息页新增「交流」：关注的仓库里有人在 issue / 讨论区发言，软件会自动把正文抓回来，按聊天样式铺开——左边是说话人的头像，上面是昵称和时间，中间是气泡正文，下面写「在 #402 交流 · 仓库名」，再下面是「查看原帖 ›」（点一下复制原帖链接）。\n"
                    + "· 抓取规则：每个关注的仓库取最近 6 条评论，登录后 2 分钟一轮、匿名 10 分钟一轮；第一次盯某个仓库只记时间点，不会把历史几百条灌进来；同一人同一句话只留一条。\n"
                    + "· 正文超长自动截到 320 字并加省略号；只有图片/附件的评论显示「（只有图片/附件）」，不会出现空气泡。\n"
                    + "· 交流消息和作者动态一样带「新消息」绿标、点开即已读；消息页顶部多了「交流」分类，未读数同步算进去。\n"
                    + "· 上一版（v1.70.0）\n"
                    + "· 下载线程可自己调：设置 → 下载线程，1/2/4/6/8/12/16 档自由选（默认 4）。2 MB 以上的文件按线程数分段并发拉，每段独立断点续传；选了立刻生效，下次任务就用新档位，重启也记得住。\n"
                    + "· 内置 GitHub 加速器开关：开启后所有 github 文件先走代理站（gh-proxy.com / gh-proxy.org / ghproxy.net），关掉就是纯直连。设置里直接显示当前选中线路。\n"
                    + "· 线路自动切换：下载前并行测速，谁快排前面；某条线路中途断流会自动拉黑 30 分钟并换下一条，三条都不行最后回落官方直连，全程不需要你手动换站。\n"
                    + "· 长按「内置 GitHub 加速器」可清空线路缓存，下次下载重新测速，遇到某段时间某条站特别慢时用这个。\n"
                    + "· 线程数与加速开关都写进本地偏好，跟「仅 Wi-Fi 下载」「下载完成震动」一样是持久设置。\n"
                    + "· 上一版（v1.69.0）\n"
                    + "· 热门仓库加了手机版同款三个筛选：时间（今天 / 本周 / 本月）、语言（15 种常用）、交流语言（中文 / English / 日本語 / 한국어 / 全部）。默认「今天 + 全部语言 + 中文」，跟手机版「探索 → 热门」的默认一致。\n"
                    + "· 筛选直接拼进官方 trending 的同一套参数（since / 语言路径 / spoken_language_code），所以榜上的仓库和排序跟手机版完全同步，不是搜索出来的近似结果。\n"
                    + "· 网络走 GitHub 手机版同一套接口：优先 github.com/trending 官方页面（直达 + 三条加速线路依次试），哪条先通就走哪条并记住它；只有页面解析失败时才退回 api.github.com 官方搜索接口兜底。\n"
                    + "· 空了自动放宽：选的交流语言/语言下没有结果时，先放开交流语言、再放开语言各重取一次，不会让你对着空列表；实在没有才回随机推荐。\n"
                    + "· 描述里的 HTML 实体（&amp; 之类）顺手转回正常字符，不再显示成乱码；列表底部提示会带上当前筛选，例如「GitHub 今天热门 · 20 个 · 共 +301 星 · 中文」。\n"
                    + "· 上一版（v1.68.0）\n"
                    + "· 修「开了界面动效，我的关注一直抖」：关注面板原来是先清空列表再比内容签名，清空后条数永远是 0，等于每 15 秒都整页重建 + 重播进场动画。现在先比签名，没变化就一个 View 都不动；进场动画也只在第一次铺列表时播，内容变了直接换、不重播。关注页（FollowActivity）同样处理。\n"
                    + "· 首页改成秒级静默后台刷新：每 20 秒在后台换一批数据，不动标题、不弹骨架、不清列表、不滚回顶部；新数据和当前完全一样就彻底不刷新界面，肉眼看不到任何跳动。下拉刷新仍是手动强制重来。\n"
                    + "· 热门仓库真·对接 GitHub 手机版：以前用的是「星标>300」的搜索近似，现在直接抓 github.com/trending 的今日榜 HTML（直达 + 三条镜像依次试），解析仓库、描述、语言、总星标和「今日 +N 星」，顺序与手机版热门一致；页面解析不出来才退回搜索接口，不会空页。\n"
                    + "· 热门列表底部文案改成「GitHub 今日热门 · N 个 · 今日共 +X 星」，跟手机版对得上。\n"
                    + "· 上一版（v1.67.0）\n"
                    + "· 修「我的仓库点开一次、返回后再点打不开」：仓库文件面板关掉时没把「正在打开」的标记复位，第二次点会被自己当成重复操作直接吞掉。现在面板一关就解锁，关几次都能再点开。\n"
                    + "· 首页分类栏加「热门仓库」：点一下直接看 GitHub 手机版那份热门榜（最近 30 天有推送、星标 300 以上的仓库，按星标排），列表、骨架屏、下拉刷新都跟着走；取不到会自动退回随机推荐。\n"
                    + "· 设置新增「设备信息」：手机型号、Android 版本、屏幕分辨率与 dpi、内存、CPU 架构、本机 IP、公网出口 IP、应用版本与包名；长按或点「复制全部」可整段带走。\n"
                    + "· 消息列表滚动位置修复：之前记录的是内层容器的滚动量（永远是 0），所以刷新必回顶部；改为读外层滚动容器，刷新后留在原位。\n"
                    + "· 顺手把热门/未读/作者最新接进首页与机器人，路径统一，不再各写一套。\n"
                    + "· 上一版（v1.66.0）\n"
                    + "· 消息页新增「新消息」绿标签：未读才显示，点开这条就消失、红点同时变灰，不用再手动点「已读」。\n"
                    + "· 消息列表防闪：内容没变就不重建列表，刷新时保留滚动位置，不会再整页跳回顶部。\n"
                    + "· 首页自动刷新彻底静默：每 5 分钟在后台换一批数据，界面不闪、不清空、不闪白；只有内容真变了才更新，并且热门换成「近期活跃 + 高星」口径。\n"
                    + "· 修「随机推荐没内容却说已推荐」：现在先判断真的拿到了列表才提示数量，空结果或接口失败直接跳过、继续换下一批，不会再假报。\n"
                    + "· 分类只留「全部」：除全部以外的归类（新版本/可更新/系统等）从商店页移除，归类交给消息页。\n"
                    + "· 对接 GitHub 手机版热门：新增热门数据源，取最近 30 天有推送、星标 300 以上的仓库，按星标排序；首页自动刷新就用这份榜单，取不到自动退回原推荐。\n"
                    + "· 机器人指令继续扩容：新增「热门仓库」（列 12 个热门）、「未读」（报未读条数与来源）、「作者最新 xxx」（该作者最后更新时间 + 最近 8 条公开动态）、「问 xxx」（本地指令不匹配时直接联网搜索再回答）。\n"
                    + "· 关注更新同步到聊天页：关注里有新资源/新版本时，机器人聊天页会主动播报，并同步进消息列表、弹系统通知。\n"
                    + "· 清理死代码：删掉全项目 0 引用的 AuroraBackground、Installed 两个类，源码更干净。\n"
                    + "· 上一版（v1.65.0）\n"
                    + "· 修文件管理一开 zip 就卡死：以前不管什么文件都去拉全文再塞进文本框，900 多 KB 的压缩包既拉不动也会卡界面。现在先看后缀——zip/apk/ipa/图片这类直接说明「二进制不能预览」，按钮变成「复制下载链接」；文本文件才读，超过 1 MB 不给预览，超长内容只留前 20 万字符并注明已省略。\n"
                    + "· 读过的文本会记一份内存缓存，同目录来回点不再重复拉；解析失败/空文件给的是人话提示，不会留「正在读取…」的空框。\n"
                    + "· 机器人指令扩容：新增「我的关注」「查作者」两条，问「作者 xxx」会报主页信息、仓库数、关注者、账号创建时间；「我的关注」逐个报当前版本与可更新数量。\n"
                    + "· 机器人会主动报信：打开聊天页时，把「我的关注」里上次之后新增的可更新/作者动态搬进对话（最多 6 条），不用自己去翻消息页。\n"
                    + "· 上一版（v1.64.0）\n"
                    + "· 修「切页面时时间残留」：关注/消息面板的底色原来是 97% 不透明，首页那张时间卡会从底下透上来，看着像时间没清掉；现在完全不透明，透不上来。\n"
                    + "· 去掉首页「换一批」：手动按钮下线，改成前台每 5 分钟自动换一批，回到前台也会补一次；下拉仍可立刻换。\n"
                    + "· 资源卡不再贴「AI 识别 · 分类」角标，界面更干净（标签只留给「可能想找」）。\n"
                    + "· 版本列表加缓存：同一个资源第二次点开直接秒出，不再每次都转圈；读失败还是原来的提示。\n"
                    + "· 搜索历史长按可删单条，不用整组清空。\n"
                    + "· 机器人变全局悬浮球：挂在最外层，切到哪个页面都在；可拖动，点一下开对话，长按收起。\n"
                    + "· 机器人会说「我的关注」：问它「我的关注 / 作者动态 / 追更」，直接列出每个关注当前版本、谁可更新，共几个能升级。\n"
                    + "· 新增「LSP 模块」入口：在我的 GitHub 里一键搜 LSPosed 模块类资源。\n"
                    + "· 修文件管理连点卡住：同仓库重复点开会被拦掉（之前会叠两个面板、两套请求，看着像点不动）。\n"
                    + "· 上一版（v1.63.0）\n"
                    + "· 修「写完脚本 404 / 没权限」：GitHub 规定令牌没有 workflow 权限时，写 .github/workflows 一律拒绝。现在令牌页默认勾选 repo + workflow；失败时直接弹「数字选项」——输入 1 补授权、2 只传源码跳过编译、3 再试一次、4 复制官方提示，按数字就能继续。\n"
                    + "· 我的 GitHub 加「权限自检」：读出令牌真实权限，缺 repo / workflow 会直说，并给一键补授权；另外加了「上传源码」入口，直接从账号页进上传与解包，不用回首页绕。\n"
                    + "· 修设置弹窗滑成「长方体」：圆角改画在滚动容器上、卡面透明。原来圆角画在卡片上，一滚动卡片的直角边就从滚动框里切出来，看着像变成方板。\n"
                    + "· 主界面装进「虚拟手机」：整个页面套了一圈圆角屏幕（30dp 圆角 + 外留边），滚动内容都在屏幕里，不会露出直角。\n"
                    + "· 修时间遗留：重复进首页会叠加第二张时间卡，旧日期留在上面。现在只建一张；回到前台也会立刻校准时间，不用等 20 秒。\n"
                    + "· 上一版（v1.62.0）\n"
                    + "· 修「圆角跑出来」：作者主页和设置弹窗都加了按圆角裁切（clipToOutline + 圆角 Outline），长列表滚到边缘时不会再从直角处露出来，也不会被撑成方块。\n"
                    + "· 每个版本多了「链接」按钮：点开是分类清楚的复制菜单——仓库主页 / 本版本发布页 / 作者主页 / 每个文件直链（APK、IPA、源码、压缩包逐条标明）/ 本版本源码归档 / 最新版下载页，想复制哪一个一目了然；长按版本标题也是同一个菜单。\n"
                    + "· 消息页加「已读」：一键把消息全标已读、红点清零，跟「清空」分开；清空改成带二次确认，不会手滑删光。\n"
                    + "· 设置里加「图标 / 头像缓存」：显示当前占了多少内存，点一下只清图片缓存，不动下载记录和关注。\n"
                    + "· 长按也能拿链接：关注列表长按某条复制它的仓库链接，作者主页长按名字或头像复制作者主页链接。\n"
                    + "· 清掉一段没用上的旧代码（顶部置顶作者那块剩下的渲染函数），少一份维护负担。\n"
                    + "· 上一版（v1.61.0）\n"
                    + "· 修第三方工具打包报错：AndroidManifest 里补上 uses-sdk（minSdk 24 / targetSdk 33）和 tools:overrideLibrary，CodeAssist / AIDE 那类注入清单不会再报 minSdkVersion 1 冲突，随之而来的「未知实体 R」会一起消失。\n"
                    + "· 设置能往下滑了：弹窗从线性布局换成可滚容器，最高占屏幕 84%，内容多于屏幕时在里面滚，不会被切掉一截。\n"
                    + "· 修作者主页底部被导航压住：浮窗底部多让出一条（至少 96dp），最后一排资源不再藏在底部导航后面。\n"
                    + "· GitHub 头像能点：点自己的头像直接进「作者主页」，看资料、仓库、关注与粉丝，跟看别的作者一样；新增「复制主页链接」。\n"
                    + "· 链接能拿走：长按资源页里的作者卡复制仓库链接，长按某个版本标题复制该版本的发布页链接（发人、存档都方便）。\n"
                    + "· 新增「界面动效」开关：关掉后进场、按压、骨架这些动画全部跳过；列表进场只做前 6 条，换排序不再播默认动画，低端机也能稳住高刷手感。\n"
                    + "· 上一版（v1.60.0）\n"
                    + "· 搜索排序不卡了：那一排「默认 / 星标最多 / 下载最多 / Fork 最多」只建一次，点的时候只换选中样式，不再整条拆掉重画；结果回来也改成「先算标签、再排一次、只刷一遍」，点标签不再顿一下、标签也不会看着像消失。\n"
                    + "· 消息能清了：消息页右上角加「清空」，二次确认后清掉全部消息和未读红点，关注列表和本机已装记录都不动。\n"
                    + "· 关注 / 消息不再一直闪：以前定时刷新是每次都把整页拆了重建，现在先比对内容，捏得出差别才重画，而且重画后停在原来的位置。\n"
                    + "· 关注列表补上作者头像：优先用作者头像，加载不到才退回名字首字母色块。\n"
                    + "· 消息也带头像了：每条消息左边是作者头像，标题写清「谁 · 什么时候 · 发了什么软件」。\n"
                    + "· 设置重新整理成「下载 · 提醒 · 关注」一组，新增 6 个看得懂的开关：自动检查更新、新版本发通知、仅 Wi-Fi 下载、下载完成震动、可更新排最前、隐藏已装关注的，每个下面都写了一句人话说明。\n"
                    + "· 上一版（v1.59.0）\n"
                    + "· 顶部那张「置顶推荐」撤掉了：不再有固定不动的作者卡和单独一排小行，推荐的东西直接混进搜索结果里，跟其他结果长得一模一样，只在名字右边多一个蓝色「可能想找」标签。\n"
                    + "· 关键词命中作者的资源优先靠上：只要某个作者名下有一条资源的名字/描述/仓库地址对上了关键词，他名下其他资源也一起往上抬；再叠加名字完全匹配、前缀匹配和星标的微调，所以搜「九号电动车」时九号相关的几条会成组排在前面。\n"
                    + "· 首页输入时的推荐也统一了：现在弹出来的是「可能想找的资源」，用首页同款卡片（色块图标 + 名字 + @作者 · ★星标 + 两行简介 + 蓝标签），点一下直接进版本页，不再是一排胶囊词。",
            "v1.58.0\n"
                    + "· 搜索联想换成真数据：不再拿本机历史凑数，输入就同时搜 GitHub 的作者和资源，返回「@作者」和「资源名 ★星标」两类结果，各带橙/蓝标签，底部一行「搜索全部结果」一键展开完整搜索；点作者直接进主页，点资源直接进版本页。\n"
                    + "· 排序四档随你挑：默认（按匹配度）/ 星标最多 / 下载量最多 / Fork 最多，点一下就地重排；下载量是逐个仓库累加发行文件真实下载数（前 12 个），统计时会有提示，不会拿假数字充数。\n"
                    + "· 置顶作者能手动换了：推荐卡右上角「换一个 ↻」，按匹配分从高到低轮换，挑到对的人为止。\n"
                    + "· 修「我的 GitHub」显示错乱：现在先显示本机保存的账号名，头像加载成功才替换，读取失败也不会整块空白；同时把账号、仓库、令牌分区摆清楚。\n"
                    + "· 我的 GitHub 补齐官方功能：新建仓库（可设私有）、编辑资料（昵称/简介）、退出登录；点仓库直接进文件管理——新建文件（写内容即提交）、查看文件内容、整段复制、删除文件、删除仓库，全部在软件里一步到位。",
            "v1.57.0\n"
                    + "· 搜索结果能排序了：结果上方一排筛选胶囊——相关度 / 星标最多 / Fork 最多，点一下原地重排，不用再搜一次（GitHub 官方搜索的排序口径，下载数官方没给接口，所以没硬凑）。\n"
                    + "· 搜索框上面一直能再搜：搜完不关窗，改词按回车或点「搜索」直接出下一轮；输入时下面立刻弹候选词，一点就搜。\n"
                    + "· 首页搜索也开始「边打边猜」：输入一个字就往下弹一块玻璃面板，上面是候选词，最下面是从当前列表里挑出的「可能想找」资源（带蓝标签、星标数），点一下直接进详情，不用先搜再看。\n"
                    + "· 搜索窗继续保留「置顶推荐」：按关键词把最对得上的作者置顶，副标题写清相关资源数与总星标，点进去就是作者主页。",
            "v1.56.0\n"
                    + "· 「GitHub」也改成页内切换：点底部 GitHub 直接在首页上层展开，跟关注、消息同一套切层动效，不再新开页面；再点一下或按返回键收回首页。\n"
                    + "· 我的 GitHub 换柔光玻璃：账号卡（头像、@名字、公开仓库数、关注者、当前额度）+ 我的仓库卡（最近更新的 8 个仓库，点开就是资源页，能直接下发行版），跟整套玻璃质感统一。\n"
                    + "· 令牌不用再跳浏览器：新增「在软件内获取令牌」，内置页面打开 GitHub 的令牌创建页（已预勾 repo），登录、生成都在 App 里完成，生成后点「读取剪贴板」自动验证并存好，立刻生效。\n"
                    + "· 也可以手动粘令牌：玻璃小窗粘进去，点「保存并验证」当场校验，成功提示登录名，失败说清原因。",
            "v1.55.0\n"
                    + "· 关注、消息改成页内切换：点底部导航直接在首页上方切一层（商店 / 关注 / 消息三个位置高亮跟着走），不再新开页面，也没有返回箭头——再点一下当前项或按返回键就收回首页，跟应用商店的底部标签一个手感。\n"
                    + "· 关注哪个系统就只给哪个系统：点「关注 APK」后，弹窗里所有后缀是 .ipa 的资源包整行都不出现，连只发了 IPA 的版本也一起收起来，只留这个作者发的 APK；点「关注 IPA」同理。只有「关注全部」才把两个系统都摆出来。\n"
                    + "· 不再有「APK 未发布」这种灰色占位：那一行字撤掉了，缺就干脆不显示；万一这个作者压根没发过你要的系统，列表里只留一句「该作者还没有发布 APK 版本，换成关注全部可以看到其他系统的包」。\n"
                    + "· 「我的关注」不再谎报可更新：关注 APK 时，作者哪怕发了版本号更高的 IPA，也不会变成绿色的可更新——比较对象换成该作者最新发布的 APK，跨系统不比较，装的是安卓就只认安卓。\n"
                    + "· 机器人开始真正盯资源：除了消息列表里的播报，关注的作者一发布资源，锁屏 / 通知栏也会收到一条「机器人播报 · N 个新发布」，展开就是每人一行「@作者 时间 发布了什么（本机可更新）」。",
                        "v1.54.0\n"
                    + "· 消息里的时间终于是「作者真正发布的时间」：以前写的是检查到的时刻，现在直接取 GitHub Release 的发布时间，标题变成「作者 xzM28 在 12-25 16:15 发布的 Shizuku 可以更新了」；右侧那条消息自己的时间仍是收到消息的真实时间，两边各归各位。\n"
                    + "· 版本列表按关注类型排：关注的是 IPA，弹窗里就把 IPA 顶到最上，APK 排后面；关注 APK 反过来。这个版本没发对应包时，列表最上面直接写一行灰色的「IPA 未发布 · 这个版本没有 IPA」，点不动，不会让人以为筛漏了。换关注类型后列表立刻按新口味重排。\n"
                    + "· 关注什么就提醒什么：关注 APK 的作者只发 iOS 包时不再推消息、也不进计数；只有「关注全部」才全部收。\n"
                    + "· 消息里的「系统」分类改成「机器人」：现在它不只是报错，而是把关注的作者这一轮的全部动态和发布资源汇总成一条 AI 播报（「关注的作者有 N 个新发布」+ 每人一行「@作者 时间 发布了什么」），限流和异常提示也归在这个分类里。",
            "v1.53.0\n"
                    + "· 下载进度胶囊改成全局：不再只挂在首页，关注、消息、下载任务、作者页、商店、上传这些页面都能看到同一条进度，切页不断、删任务即收起。\n"
                    + "· 提示条全部换成柔光玻璃：系统 Toast 的黑色小方块退役，改成底部一颗白玻璃胶囊（深色模式是磨砂黑），文字浮在玻璃上，跟这套 UI 一致；提示出现带动画，1.7 秒后自己淡出。\n"
                    + "· 消息标题补全来源：现在写「作者 xzM28 在 12-25 16:15 发布的 Shizuku 可以更新了」，新版本消息同样带上「谁、什么时候、发布了什么」，不用点进去才知道是谁的。",
            "v1.52.0\n"
                    + "· 修底部角标「只剩一条红边、看不见数字」：根因是导航项容器默认会裁剪子 View，探出图标边界的角标被切掉了。现在从角标到导航条整条祖先链都关掉裁剪，数字能完整露出来。\n"
                    + "· 作者动态按作者归类：同一个作者 24 小时内的发版、提交、新建仓库、issue / PR、论坛讨论、主页变化全部并进同一条消息，一个作者只占一个位置；点标题展开 / 收起，点具体某条直达作者主页。\n"
                    + "· 作者消息改成 AI 式总结：标题「@作者 · 作者动态」，副标题自动写成「共 N 条动态 · 最新：…”」，展开后每条都带「时间 + 做了什么」；发版那条会自动附上 Release 正文的要点。\n"
                    + "· 新增作者动态系统通知：一句话说清「关注的作者有新动态：@某人 发布了某资源 ……」，多条合并成一条，不刷屏。\n"
                    + "· 「可更新」标重点：消息里这类条目多一枚红色「重点关注」标签，关注页对应行的标签也改成「重点关注 · 可更新」。",
            "v1.51.0\n"
                    + "· 下载进度胶囊挪到右下角（导航条上方），不再压在状态栏和时钟上；挂载方式也改成真正的右下角对齐。\n"
                    + "· 修「暂停后删掉下载记录，胶囊还卡在旧百分比」：每一帧都按当前任务表重新判定，没有进行中 / 排队中的任务就立刻收起，删了、停了、清空了都不会残留。\n"
                    + "· 胶囊可点：下载中点一下暂停（变成黄色 ⏸ 和「再点一下继续」），再点继续；暂停后 8 秒内都能点回去。\n"
                    + "· 下载完成胶囊变成「✓ 安装」，点一下直接进系统安装器；没权限会提示去开「安装未知应用」，安装包被删了也会明确提示。\n"
                    + "· 底部数字角标重做：去掉吃掉宽度的白描边、加宽到 17dp、字号提到 10sp，数字不再被裁成一条红色细边；每 15 秒跟最新未读数同步一次。",
            "v1.50.0\n"
                    + "· 自动检查提到 3 秒一轮：登录 GitHub 后每 3 秒自检一次（关注超过 4 个按倍数自动放慢，别让一轮没跑完就叠下一轮）；没登录仍是 5 分钟，因为匿名接口只有 60 次/小时，硬跑 3 秒只会一直吃限流。消息页 / 关注页顶部会直接写清当前节奏。\n"
                    + "· 底部导航角标补上统计：关注 = 可更新 + 新版本未读数（没有消息时也会按关注资源里「最新版 > 关注版」的数量兜底），消息 = 全部未读；红色数字、变化时弹一下、99+ 封顶。\n"
                    + "· 修「随机推荐只出两个」：一页凑不够 4 个时会换个关键词自动补一批，最多补 2 次，推荐上限从 5 提到 6，不会再只留两条还挂着「暂时没抽到资源」。\n"
                    + "· 点「关注」「消息」改成淡入淡出的翻页效果（缩放到 100% + 透明度渐变），不再左右硬滑。\n"
                    + "· 全站换成小米柔光玻璃：高不透明白底 + 顶部柔光 + 1dp 内白边 + 一圈很淡的外发光，导航条、卡片、弹窗、关注 / 消息列表统一质感，深色模式是磨砂黑玻璃。\n"
                    + "· 新增「灵动岛」下载进度：开始下载时从屏幕顶部中间垂下一颗黑色胶囊，显示文件名、百分比和细进度条，下完变成「✓ 完成」并在 2.2 秒后自动收起。",
            "v1.49.0\n"
                    + "· 关注 / 消息变「活」的：软件在前台时每 15 秒自检一次，到点就静默刷新——登录 GitHub 后 60 秒一轮，没登录 5 分钟一轮（匿名接口只有 60 次/小时，跑太快反而会被限流）。被限流会自动减速 20 分钟并留一条系统消息说明。\n"
                    + "· 底部导航改红色数字角标：「关注」显示可更新 + 新版本未读数，「消息」显示全部未读数，条数变化时角标弹一下，超过 99 显示 99+。\n"
                    + "· 新增「作者动态」分类：自动盯住你关注资源背后的 GitHub 作者，抓他的发版、提交、新建仓库/标签、issue、PR、论坛讨论（Discussion）以及主页变化（简介、公开仓库数），逐条进消息，点开直达作者主页。\n"
                    + "· 第一次盯某个作者只记账不刷屏，之后只推新的；事件按 id 去重，同内容 3 天内不重复。\n"
                    + "· 接口加了自适应：登录后走官方授权直连（5000 次/小时），没登录走镜像竞速；作者主页 6 小时最多查一次，省额度。",
            "v1.48.0\n"
                    + "· 消息分类：消息页顶部分「全部 / 新版本 / 可更新 / 系统」四个胶囊，带条数，点一下只看这一类；每条消息带类型徽章与时间。\n"
                    + "· 每条更新提醒都带「更新内容介绍」：自动从作者 Release 正文里抽出要点（去 Markdown、去链接、取前几条），直接显示在消息卡里，不用点进去猜改了什么。\n"
                    + "· 自动检测旧版：检查时先比「本机已装版本 vs 作者最新版本」，本机落后就单独记一条橙色「可以更新」（本机 vX → 最新 vY），不再混在普通新版本提醒里。\n"
                    + "· 触发更及时：装/卸任何应用都会立刻重查（系统广播），我们自己的自动安装更是装完就查；消息页右上新增「检查」可手动立即重查。\n"
                    + "· 通知文案跟着变：只有旧版可更新时，通知标题是「有软件可以更新 / 你装的版本旧了」，不再一律说「发布了新版本」。",
            "v1.47.1\n"
                    + "· 修「下完了进度条还卡着」：收尾那一下的取消通知以前被 700ms 节流挡掉了，任务已结束、进度条却停在 98%；现在收尾永远立刻执行，已完成的任务也按满进度计入，不再差最后几个百分点。\n"
                    + "· 修「点完成通知没反应」：原来点它只是回到下载列表，而任务早被自动清空，看着像坏了。现在点通知直接进系统安装器；没有「安装未知应用」权限就带去授权页。\n"
                    + "· 新增「下载完自动安装」：软件在前台时，APK 一下完就自动弹安装器；在后台不弹（系统限制），交给完成通知点一下安装。设置里可关。\n"
                    + "· 同一份 APK 的完成通知标题直接写「点此安装」，文案不再含糊。",
            "v1.47.0（本版）\n"
                    + "· 修状态栏进度条卡顿：通知的组装和投递搬到独立后台线程，渠道只建一次，进度改成固定 1 秒一跳、只增不减，内容没变就不重发；下载页也不再每秒整页重建，只就地更新数字和进度条。\n"
                    + "· GitHub 通道换成实测最快：新增 gh-proxy.org，下载前并行拉 256KB 测真实吞吐再排序，结果缓存 30 分钟；某条线路半路断掉自动拉黑 30 分钟。\n"
                    + "· 全局动效：加载有骨架屏（高光扫过），下拉刷新带小转圈和回弹、成功/失败给明确颜色，列表项错峰浮入，按钮与卡片按下回弹，底部导航点击图标弹跳。\n"
                    + "· 页面跳转统一成套动画：新页从右侧滑入、当前页缩小变暗，返回时反向还原（首页、商店、关注、消息、下载、设置等全部生效）。\n"
                    + "· 速度显示做了平滑，数字不再一跳一跳；存盘改为合并写入，减少下载时抢磁盘。",
            "v1.46.1（本版）\n"
                    + "· 关注按钮旁边直接带类型选择：关注 全部 / 关注 APK / 关注 IPA，选哪个就按哪个关注；已关注的改类型会立刻生效。\n"
                    + "· root 打通：进软件自动复查一次是否已授权，顶部/首页用一句短提示告诉你是「已授权最高权限」还是「未授权、走普通权限」。\n"
                    + "· 设置里新增两项：\n  · root 权限 · 已授权 / 未授权 / 未检测（点一下重新检测，会弹系统授权框）\n  · root 增强检测开关（关掉后不再碰 root，只用普通权限）\n"
                    + "· 拿到 root 时会额外读 /data/app，把桌面隐藏的安装也并进识别池；没 root 不影响任何功能。\n"
                    + "· 修关注页筛选胶囊点一次就把 root 状态胶囊刷没的问题。",
            "v1.46.0\n"
                    + "· 装没装不再靠「本软件下过没」：直接用系统权限列出全机应用（含商店/浏览器装的），按应用名、包名、版本三项打分识别。\n"
                    + "· 识别结果分三档：确定（直接认并记住包名）/ 疑似（弹候选让你点一下确认）/ 认不出（提示可下载）。确认一次以后就精确比对版本。\n"
                    + "· 关注页按类型筛：全部 / APK / IPA，选中的类型排前面；每行标出类型和包名。\n"
                    + "· 检查完成后直接给结论：已安装 / 可更新 / 可下载，顶部汇总一行数字。\n"
                    + "· 认不出的可长按 →「手动指定本机已安装的应用」（列出全部第三方应用，挑一个就绑定）。\n"
                    + "· 可选 root 深度检查：系统弹 root 授权，同意后额外列 /data/app 里隐藏的安装；不给 root 也能正常用。",
            "v1.45.2\n"
                    + "· 修「下完装了却一直显示未安装」：下载一完成就立刻从 APK 里读出包名记下来（以前要等下次扫描，而那会儿任务已经被「自动清空」删掉，所以永远学不到）。\n"
                    + "· 多两条兜底：即使任务被清空，也会翻下载目录里文件名带仓库名的 APK 补学；包名会单独记一份「仓库→包名」，先下载后关注也能接上。\n"
                    + "· 版本比对更明确：作者版更高 → 绿色「可更新」；本机版更高（自己装了新版）→ 「本机较新」；一致 → 「已最新」。\n"
                    + "· 资源详情里的信息胶囊与安装按钮同步用新识别结果（有新版时按钮是橙色「更新」）。",
            "v1.45.1\n"
                    + "· 修闪退：点任意资源、在关注页点资源都会闪退——原因是「关注」按钮插入位置越界（索引超出子 View 数量），现在做了夹紧处理，主界面/关注页/消息页都能正常打开资源详情。\n"
                    + "· 资源详情对布局异常整体兜底，真出意外也只提示一句，不会把应用带走。\n"
                    + "· 识别本机装没装：关注记录里有包名就直接查；没有就按包名做保守匹配，标题下会显示「本机已装 vX.X.X」。\n"
                    + "· 安装包按钮会按版本判断：远程更高显示橙色「更新」，一样显示「已装」，更低显示「重装」，都没有才显示「下载」。\n"
                    + "· 首次进首页会引导授权：通知（系统弹窗）+「安装未知应用」（跳系统设置），并说明为啥要查已安装应用。",
            "v1.45.0\n"
                    + "· 资源详情新增「♡ 关注」：点一下就把这个资源收进关注列表，并直接带到「关注」页。\n"
                    + "· 新增「关注」页：每条显示本机装的是哪个版本、作者最新是哪个版本，能更新的打绿标「可更新」。\n"
                    + "· 判断依据是包名：下过它的 APK 后软件会自动从安装包里读出包名，再用系统查本机同包名应用的版本，远程更高才提示更新。\n"
                    + "· 底部导航新增「消息」：关注的资源发新版会记一条，未读时图标上有红点；点消息直接回到那个资源的版本列表。\n"
                    + "· 发新版同时发一条系统通知，点开进消息页；同一条资源的同一个版本只提醒一次。\n"
                    + "· 回到首页/关注页会自动检查（10 分钟内不重复请求，省 GitHub 限额），关注页也可手动「检查更新」。",
            "v1.44.1\n"
                    + "· 作者主页改成浮窗：从资源详情里点头像，不再整页切换，而是弹一张小卡片盖在当前页（甚至盖在资源详情弹窗上），返回或点暗区就退回上一层。\n"
                    + "· 浮窗是圆角卡片 + 四周留边，遮住的内容不丢，可以边看边退。",
            "v1.44.0\n"
                    + "· 首页顶部改成一张柔光小卡：大号时间居中、日期与天气胶囊同一行，不再像几行飘字。\n"
                    + "· 搜索框改成实心白底 + 左侧放大镜图标，输入区更清楚（原来半透明底在渐变上略糊）。\n"
                    + "· 分区标题「随机推荐」加粗、加字距，跟卡片层次拉开。\n"
                    + "· 底部导航加活跃态：当前页「商店」用淡蓝胶囊底 + 蓝色图标文字，另外两项保持灰，位置一眼可辨。",
            "v1.43.0\n"
                    + "· 背景彻底换掉：不再用自绘的极光 View（它在这台机器上只铺了半屏，下半截是空的），"
                    + "改成一张铺满的静态渐变图 bg_home（紫→蓝→薄荷三层柔光），直接给根布局和窗口当背景。\n"
                    + "· 好处：Drawable 由系统拉伸填充，不存在「测量出半屏」的问题；同时少了 25fps 的重绘，滑动更省电更顺。\n"
                    + "· 所有页面（首页/商店/机器人/上传/下载/作者主页等）统一用这张底图，风格一致。",
            "v1.42.0\n"
                    + "· 黑边根因处理：把「窗口底色」从纯色改成和首页同色系的渐变图（bg_window），写进主题 windowBackground，"
                    + "并给首页根布局也铺同一张图。这样无论系统栏、刘海区还是窗口尺寸怎么变，露出来的都是渐变底而不是黑。\n"
                    + "· 顺带修正状态栏/导航栏图标明暗跟随主题，浅色背景下图标是深色，不会再出现白字看不清。",
            "v1.41.0\n"
                    + "· 首页时间 + 天气改为居中排版：大号时间单独一行，下面一行「12月25日 周五 · 南宁 11° 阴」。\n"
                    + "· 修复下拉刷新提示压在插画上看不清：改成白色实心胶囊、移到最上方，不拉时完全隐藏。\n"
                    + "· 首页根布局补上主题底色的兜底：即使某些窗口模式极光没铺满，露出来的也是浅色背景，不再是黑块。",
            "v1.40.0\n"
                    + "· 修复首页状态栏/导航栏区域露出黑条：把系统栏设成透明并把窗口底色改成主题色，极光能铺满整屏。\n"
                    + "· 修复底部导航条半透明、下面列表文字透上来糊在一起：导航条改成不透明卡，列表底部留白从 132dp 加到 150dp。\n"
                    + "· 首页顶部新增时间、日期、天气：时间每 20 秒自更新；天气走 open-meteo（免密钥），点天气胶囊可改城市，"
                    + "默认南宁，弱网先显示上次结果。",
            "v1.39.0\n"
                    + "· 修复机器人聊天消息一字一行、几乎看不见。原因：v1.38 给气泡外面包了一层 wrap_content 的 LinearLayout 放时间戳，"
                    + "这层在 ScrollView 里被按最窄宽度测量，长文本就被压成一字一行；现在气泡直接进列表，时间戳单独一行。\n"
                    + "· 修复能力面板每次进页面都重复叠加一份，改成全局只挂一份。\n"
                    + "· 修 GitHub 搜索结果滑动卡顿：极光背景每帧都在重绘整屏渐变，弹窗盖上来也没停；现在窗口失焦自动暂停动画，"
                    + "并把每帧都新建的渐变对象移到尺寸变化时创建。\n"
                    + "· 资源卡把固定背景移到 ViewHolder 创建时设置，绑定阶段少一次 Drawable 分配；搜索列表开启固定尺寸与视图缓存。",
            "v1.38.0\n"
                    + "· 机器人对话加时间戳：每条回复下面一行小字（HH:mm），对着日志排查时间点更方便。\n"
                    + "· 能力面板可收起：点标题「我能做什么」就折叠，首屏不占一整屏。\n"
                    + "· 首页机器人入口改成渐变胶囊，一眼能找到，不用再在角落翻。\n"
                    + "· 作者主页/商店共用同一套资源卡（不透明底），三个页面视觉统一。",
            "v1.37.0\n"
                    + "· 设置里加「闪退日志」：把崩溃堆栈直接读出来显示，不用连电脑，还能一键清掉记录。\n"
                    + "· 资源详情弹窗加信息胶囊（★ 星数、⑂ Fork、分类），底部版本列表不变，判断值不值得下更快。\n"
                    + "· 机器人新增「限额」：看核心/搜索接口各剩多少次、多久重置，遇到 403 先查这个。\n"
                    + "· 能力面板按新指令重排，46 项一次看全。",
            "v1.36.0\n"
                    + "· 机器人新增三条调试类指令：工作流（看有哪些 Actions 流水线）、产物（看构建出来的 zip、大小、是否过期）、"
                    + "下载产物（把最新产物直接落到手机，含 apk 和 build.log）。\n"
                    + "· 商店/资源卡片换成不透明底，长描述不再糊在极光背景上；顺手修掉分类标签重复设置背景、后一次把前者覆盖的无效代码。\n"
                    + "· 上传页再瘦身：文件管理默认收起，登录后账号卡自动隐藏，一屏只剩「选源码 → 传 → 编」。\n"
                    + "· 我的 GitHub 加「权限与密钥」：一眼看到当前 Token 有哪些 scope，写清上传/编译/发版需要什么权限，换 Token 直接覆盖。\n"
                    + "· 下载页加兜底：初始化真出意外也只提示并退回上一页，同时把堆栈写进 downloads-page-error.txt，不会再整页闪退。",
            "v1.35.0\n"
                    + "· 聊天框改不透明白底，机器人回复的字不再糊在极光背景上看不清。\n"
                    + "· 修：输入关键词不弹「你可能想发」。原因：原来写死一张很小的关键词表，"
                    + "漏了「我的仓库」「能做什么」这类说法；现在建议词直接来自能力表，"
                    + "机器人说它能干什么，打两个字就推得出来。\n"
                    + "· 能力从 25 项扩到 43 项：议题、开议题、搜代码/用户/话题、发版、合并 PR、"
                    + "改简介/官网/仓库名、私有公开、协作者、重跑、取消运行、删仓库、下载源码等。",
            "v1.34.0\n"
                    + "· 修复：点「下载任务」或点通知栏进下载页闪退。\n"
                    + "· 原因：旧版下载页用 RecyclerView，任务列表在排版过程中被刷新（下载线程还在往回推进度），"
                    + "系统直接抛 IllegalStateException 把应用杀掉；点通知栏时页面重新创建、撞上的概率最高。\n"
                    + "· 做法：任务页改成 ScrollView + 手动铺行，数据有变化就整块重建，任何时候都不会在排版中间改列表。\n"
                    + "· 新增：设置里「本版更新内容」，能看到每个版本改了什么、修了哪些问题。\n"
                    + "· 优化：任务行进度、百分比胶囊、失败原因展示更清楚。",

            "v1.33.0\n"
                    + "· 机器人新增「权限」「输出状态」「源码检查」三条指令，能直接看 Token 权限、产物目录、仓库里有没有编译脚手架。\n"
                    + "· 机器人输入框按关键词自动提示可发指令（最多 4 条），少打字。\n"
                    + "· 修复：下载完成清空列表的时机改到引擎里延迟执行，不在页面刷新时动手。",

            "v1.32.0\n"
                    + "· 设置里每一项拆成独立玻璃卡，一项一个位置。\n"
                    + "· 上传页默认收起「新建仓库」，没必要的输入先藏起来。\n"
                    + "· 新增「检查 Token 权限」，读 GitHub 返回的权限范围。\n"
                    + "· 机器人首屏「我能做什么」能力面板，点一下直接发指令。",

            "v1.31.0\n"
                    + "· 机器人页、仓库卡、任务卡视觉升级：渐变徽章、圆角气泡、百分比胶囊。\n"
                    + "· 首页加版本胶囊，当前版本一眼可见。\n"
                    + "· 代码体检：去掉副作用、缓存日期格式、UA 跟随版本号。",

            "v1.30.1\n"
                    + "· 下载完成后自动从列表移除（文件保留），下载页顶部汇总进度条删掉，更清爽。\n"
                    + "· 修：百度搜索被验证码拦截时没有内容，改为五级降级（百度手机版→百度→必应→搜狗→360），全挂自动转 GitHub 搜索。",

            "v1.30.0\n"
                    + "· 机器人支持「下载 1」「下载 owner/repo」「下载源码」「话题 android」。\n"
                    + "· 搜索结果可以直接站内下载，不用跳浏览器。",

            "v1.29.x\n"
                    + "· 机器人支持搜仓库 / 搜代码 / 搜用户 / 搜话题，结果与界面搜索同源。",

            "v1.28.0\n"
                    + "· 构建状态超详细：成功率、最近三次的分支、触发人、耗时、链接。\n"
                    + "· 新增「日志 #id」，自动挑 error 行 + 尾部日志 + 关键词诊断。",

            "v1.27.0\n"
                    + "· GitHub 全权限控制台：改简介、改官网、改仓库名、私有/公开、归档、话题、分支、PR、发版、协作者、删仓库。",

            "v1.26.x\n"
                    + "· 机器人能新建 / 删除 / 上传 / 读取 / 列出仓库文件，聊天记录本地保存。\n"
                    + "· GitHub 上传页 + Actions 云端编译 APK 全链路打通。",
    };

    public static String latest() {
        return ENTRIES[0];
    }

    public static String all() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ENTRIES.length; i++) {
            sb.append(ENTRIES[i]);
            if (i != ENTRIES.length - 1) sb.append("\n\n────────────\n\n");
        }
        return sb.toString();
    }
}
