package io.github.gaboron.spwhooks.compose

import io.github.gaboron.spwhooks.HookPointCache
import io.github.gaboron.spwhooks.HostArchiveScan
import io.github.gaboron.spwhooks.lyrics.NativeLyricsTarget

import com.xuncorp.spw.workshop.api.WorkshopApi
import org.objectweb.asm.*
import java.io.File
import java.util.jar.JarFile

/** Replaces the sheet's explicit player call; Workshop skips replacements with nonzero default masks. */
data class NativePlayerTarget(
    val page: Member,
    val caller: String,
    val theme: Member,
    val chrome: List<Chrome>,
    val glassEnabled: Member,
    val glassCaller: Member,
    val sheetLocal: Member,
    val sheetExpanded: Member,
    val sheetBottom: Member,
    val sheetProgress: Member,
    val moreMenu: MoreMenu?,
    val pointerSetting: PointerSetting?,
    val windowPlayerMount: WindowPlayerMount,
    val captionThemeCallers: List<Member>,
    val fullscreenCaption: FullscreenCaption?,
) {
    data class Member(val owner: String, val name: String, val descriptor: String) {
        val parameters: List<String> get() = Type.getArgumentTypes(descriptor)
            .takeWhile { it.descriptor != COMPOSER }.map { it.className }
    }
    data class MoreMenu @JvmOverloads constructor(
        val builder: Member,
        val artistNames: Member?,
        val library: Member,
        val trackFlow: Member,
        val mediaId: Member,
        val playerState: Member,
        val lyricsActionFactory: Member? = null,
        val lyricsActionEnabled: Member? = null,
    )
    data class Chrome(val member: Member, val caller: String)
    data class WindowPlayerMount(val scaffold: Member, val caller: Member)
    data class PointerSetting(val getter: Member, val callers: Set<Member>)
    data class FullscreenCaption(val icon: Member, val caller: Member)
    private data class Call(val target: Member, val opcode: Int, val defaultMask: Int?)
    private data class Body(
        val member: Member,
        val access: Int,
        val markers: List<String>,
        val calls: List<Call>,
        val lambdaTargets: List<Member>,
    )

    val parameters: List<String> get() = page.parameters

    companion object {
        const val POINT_ID = "compose.nativePlayer"
        @JvmField
        val CACHE_CODEC: HookPointCache.Codec<NativePlayerTarget> = object : HookPointCache.Codec<NativePlayerTarget> {
            override fun encode(value: NativePlayerTarget, out: MutableMap<String, String>) {
                putMember(out, "page", value.page)
                out["caller"] = value.caller
                putMember(out, "theme", value.theme)
                out["chrome.count"] = value.chrome.size.toString()
                value.chrome.forEachIndexed { i, c ->
                    putMember(out, "chrome.$i.member", c.member)
                    out["chrome.$i.caller"] = c.caller
                }
                putMember(out, "glassEnabled", value.glassEnabled)
                putMember(out, "glassCaller", value.glassCaller)
                putMember(out, "sheetLocal", value.sheetLocal)
                putMember(out, "sheetExpanded", value.sheetExpanded)
                putMember(out, "sheetBottom", value.sheetBottom)
                putMember(out, "sheetProgress", value.sheetProgress)
                value.moreMenu?.let { m ->
                    out["moreMenu.present"] = "1"
                    putMember(out, "moreMenu.builder", m.builder)
                    m.artistNames?.let { putMember(out, "moreMenu.artistNames", it) }
                    putMember(out, "moreMenu.library", m.library)
                    putMember(out, "moreMenu.trackFlow", m.trackFlow)
                    putMember(out, "moreMenu.mediaId", m.mediaId)
                    putMember(out, "moreMenu.playerState", m.playerState)
                    m.lyricsActionFactory?.let { putMember(out, "moreMenu.lyricsActionFactory", it) }
                    m.lyricsActionEnabled?.let { putMember(out, "moreMenu.lyricsActionEnabled", it) }
                }
                value.pointerSetting?.let { p ->
                    out["pointerSetting.present"] = "1"
                    putMember(out, "pointerSetting.getter", p.getter)
                    val callers = p.callers.toList()
                    out["pointerSetting.callers.count"] = callers.size.toString()
                    callers.forEachIndexed { i, c -> putMember(out, "pointerSetting.callers.$i", c) }
                }
                putMember(out, "windowPlayerMount.scaffold", value.windowPlayerMount.scaffold)
                putMember(out, "windowPlayerMount.caller", value.windowPlayerMount.caller)
                out["captionThemeCallers.count"] = value.captionThemeCallers.size.toString()
                value.captionThemeCallers.forEachIndexed { i, c -> putMember(out, "captionThemeCallers.$i", c) }
                value.fullscreenCaption?.let { f ->
                    out["fullscreenCaption.present"] = "1"
                    putMember(out, "fullscreenCaption.icon", f.icon)
                    putMember(out, "fullscreenCaption.caller", f.caller)
                }
            }

            override fun decode(input: Map<String, String>): NativePlayerTarget {
                val chromeCount = HookPointCache.requireValue(input, "chrome.count").toInt()
                require(chromeCount in 0..32)
                val chrome = List(chromeCount) { i ->
                    Chrome(readMember(input, "chrome.$i.member"), HookPointCache.requireValue(input, "chrome.$i.caller"))
                }
                val moreMenu = if (input["moreMenu.present"] == "1") {
                    val builder = readMember(input, "moreMenu.builder")
                    val lyricsActionFactory =
                        if (input.containsKey("moreMenu.lyricsActionFactory.owner")) readMember(input, "moreMenu.lyricsActionFactory") else null
                    val lyricsActionEnabled =
                        if (input.containsKey("moreMenu.lyricsActionEnabled.owner")) readMember(input, "moreMenu.lyricsActionEnabled") else null
                    if (builder.descriptor == LYRICS_ACTION_MENU_SIGNATURE) {
                        require(lyricsActionFactory != null && lyricsActionEnabled != null) { "播放器更多菜单缓存缺少歌词操作绑定" }
                    }
                    MoreMenu(
                        builder,
                        if (input.containsKey("moreMenu.artistNames.owner")) readMember(input, "moreMenu.artistNames") else null,
                        readMember(input, "moreMenu.library"),
                        readMember(input, "moreMenu.trackFlow"),
                        readMember(input, "moreMenu.mediaId"),
                        readMember(input, "moreMenu.playerState"),
                        lyricsActionFactory,
                        lyricsActionEnabled,
                    )
                } else null
                val pointerSetting = if (input["pointerSetting.present"] == "1") {
                    val count = HookPointCache.requireValue(input, "pointerSetting.callers.count").toInt()
                    require(count in 1..32)
                    PointerSetting(
                        readMember(input, "pointerSetting.getter"),
                        List(count) { i -> readMember(input, "pointerSetting.callers.$i") }.toSet(),
                    )
                } else null
                val captionCount = HookPointCache.requireValue(input, "captionThemeCallers.count").toInt()
                require(captionCount in 0..32)
                val captionThemeCallers = List(captionCount) { i -> readMember(input, "captionThemeCallers.$i") }
                val fullscreenCaption = if (input["fullscreenCaption.present"] == "1") FullscreenCaption(
                    readMember(input, "fullscreenCaption.icon"),
                    readMember(input, "fullscreenCaption.caller"),
                ) else null
                return NativePlayerTarget(
                    readMember(input, "page"),
                    HookPointCache.requireValue(input, "caller"),
                    readMember(input, "theme"),
                    chrome,
                    readMember(input, "glassEnabled"),
                    readMember(input, "glassCaller"),
                    readMember(input, "sheetLocal"),
                    readMember(input, "sheetExpanded"),
                    readMember(input, "sheetBottom"),
                    readMember(input, "sheetProgress"),
                    moreMenu,
                    pointerSetting,
                    WindowPlayerMount(
                        readMember(input, "windowPlayerMount.scaffold"),
                        readMember(input, "windowPlayerMount.caller"),
                    ),
                    captionThemeCallers,
                    fullscreenCaption,
                )
            }

            private fun putMember(out: MutableMap<String, String>, key: String, value: Member) {
                out["$key.owner"] = value.owner
                out["$key.name"] = value.name
                out["$key.descriptor"] = value.descriptor
            }

            private fun readMember(input: Map<String, String>, key: String) = Member(
                HookPointCache.requireValue(input, "$key.owner"),
                HookPointCache.requireValue(input, "$key.name"),
                HookPointCache.requireValue(input, "$key.descriptor"),
            )
        }

        private const val PAGE = "com.xuncorp.voxzen.ui.player.PlayerScreen ("
        private const val SHEET_CONTENT = "com.xuncorp.voxzen.ui.main.surface.PlayerSheetContent ("
        private const val SHEET_LAMBDA = "com.xuncorp.voxzen.ui.main.surface.PlayerBottomSheet.<anonymous>.<anonymous> ("
        private const val SHEET_SCAFFOLD = "com.xuncorp.voxzen.ui.main.surface.PlayerBottomSheet ("
        private const val THEME = "com.moriafly.salt.ui.ChangeSaltThemeIsDark ("
        private const val TITLE_BAR = "com.xuncorp.voxzen.ui.main.titlebar.MainTitleBar ("
        private const val WINDOW_CAPTIONS = "com.moriafly.salt.ui.platform.windows.WindowsSaltWindowFrame.<anonymous> ("
        private const val FULLSCREEN_CAPTION = "com.xuncorp.voxzen.ui.window.fullscreen.FullscreenButton ("
        private const val SURFACE = "com.xuncorp.voxzen.ui.main.surface.MainSurfaceContent ("
        private const val WINDOW = "com.xuncorp.voxzen.ui.main.ComposableSingletons\$MainWindowContentKt."
        private const val GLASS = "com.xuncorp.voxzen.ui.main.surface.PlayerSurfaceGlass ("
        private const val COVER = "com.xuncorp.voxzen.ui.player.FloatPlaybackCover ("
        private const val MINI = "com.xuncorp.voxzen.ui.player.mini.MiniPlayer ("
        private const val COMPOSER = "Landroidx/compose/runtime/Composer;"
        private const val LOCAL = "()Landroidx/compose/runtime/ProvidableCompositionLocal;"
        private const val SHEET_STATE = "com/xuncorp/voxzen/ui/component/PlayerSheetState"
        private const val MORE = "com.xuncorp.voxzen.ui.player.popup.PlayerMoreMenuFlyout ("
        private const val LIBRARY_MENU = "com.xuncorp.voxzen.ui.screen.track.popupmenu.MultipleTrackPopupMenu ("
        private const val TRACK = "Lcom/xuncorp/voxzen/data/entity/Track;"
        private const val MEDIA = "Lcom/xuncorp/pisces/PiscesMediaItem;"
        private const val NAVIGATOR = "Lcom/xuncorp/voxzen/ui/navigation/Navigator;"
        private const val LYRICS_CONTENT = "Lcom/xuncorp/voxzen/service/PlaybackLyricsContent;"
        private const val MENU_SCOPE = "Lcom/moriafly/salt/ui/popup/PopupMenuScope;"
        private const val LEGACY_MENU_SIGNATURE = "($TRACK$MEDIA${NAVIGATOR}Ljava/awt/datatransfer/Clipboard;" +
            "${LYRICS_CONTENT}Ljava/lang/String;Landroidx/compose/runtime/State;$MENU_SCOPE)Lkotlin/Unit;"
        private const val LYRICS_ACTION_MENU_SIGNATURE = "($TRACK$MEDIA$NAVIGATOR${LYRICS_CONTENT}Z" +
            "Landroidx/compose/runtime/State;Lkotlin/jvm/functions/Function1;$MENU_SCOPE)Lkotlin/Unit;"
        private val markers = listOf(PAGE, SHEET_CONTENT, SHEET_LAMBDA, SHEET_SCAFFOLD, THEME, SURFACE, WINDOW, GLASS, COVER, MINI, MORE,
            LIBRARY_MENU, TITLE_BAR, WINDOW_CAPTIONS, FULLSCREEN_CAPTION)
        private val autoHidePointer = Member(
            "com/xuncorp/voxzen/util/AppConfig", "getAutoHideMousePointerOnPlaybackScreen", "()Z",
        )
        private val captionThemeFlag =
            Member("com/moriafly/salt/ui/window/SaltWindowProperties", "getCaptionButtonIsDarkTheme", "()Z")

        private val prefilters = listOf("com.xuncorp.voxzen.ui.", "com.moriafly.salt.ui.")

        @JvmStatic
        fun scanTarget(): HostArchiveScan.Target<NativePlayerTarget> = object : HostArchiveScan.Target<NativePlayerTarget> {
            override fun pointId(): String = POINT_ID
            override fun markers(): List<String> = markers
            override fun prefilters(): List<String> = prefilters

            override fun readCached(
                jar: HostArchiveScan.JarAccess,
                cache: HookPointCache,
                identity: HookPointCache.HostIdentity,
            ): NativePlayerTarget? = cache.read(identity, POINT_ID, CACHE_CODEC)

            override fun openCollector(): HostArchiveScan.Collector<NativePlayerTarget> =
                object : HostArchiveScan.Collector<NativePlayerTarget> {
                    private val bodies = mutableListOf<Body>()

                    override fun accept(entryName: String, classBytes: ByteArray, latin1Pool: String) {
                        bodies += read(classBytes)
                    }

                    override fun finish(
                        jar: JarFile,
                        cache: HookPointCache,
                        identity: HookPointCache.HostIdentity?,
                    ): NativePlayerTarget {
                        val resolved = resolveBodies(jar, bodies)
                        if (identity != null) cache.write(identity, POINT_ID, CACHE_CODEC, resolved)
                        return resolved
                    }
                }
        }

        @JvmOverloads
        fun discover(
            host: File = NativeLyricsTarget.hostArchive(WorkshopApi::class.java),
            cache: HookPointCache = HookPointCache.disabled(),
        ): NativePlayerTarget = HostArchiveScan.resolve(host, cache, scanTarget())

        private fun resolveBodies(jar: JarFile, bodies: List<Body>): NativePlayerTarget {
                val page = bodies.filter { body -> body.markers.any { it.startsWith(PAGE) } }.singleOrNull()
                    ?: error("无法唯一确认播放页面入口")
                val args = Type.getArgumentTypes(page.member.descriptor)
                require(page.access and Opcodes.ACC_STATIC != 0 && Type.getReturnType(page.member.descriptor) == Type.VOID_TYPE &&
                    args.size == 7 && args[0].descriptor == "Lkotlin/jvm/functions/Function0;" &&
                    args[1] == Type.BOOLEAN_TYPE && args[2].sort == Type.OBJECT &&
                    args[3].descriptor == "Landroidx/compose/ui/Modifier;" && args[4].descriptor == COMPOSER &&
                    args[5] == Type.INT_TYPE && args[6] == Type.INT_TYPE) { "播放页面签名已改变" }
                val sites = bodies.filter { body -> body.member.owner != page.member.owner }.flatMap { body ->
                    body.calls.filter { it.target == page.member }.map { body to it }
                }
                require(sites.size == 1) { "播放页面调用不唯一（${sites.size}）" }
                val (caller, call) = sites.single()
                // SPW can place this call in a dedicated composable or directly in the sheet lambda.
                val sheetContent = caller.markers.any { it.startsWith(SHEET_CONTENT) || it.startsWith(SHEET_LAMBDA) }
                require(sheetContent && call.opcode == Opcodes.INVOKESTATIC && call.defaultMask == 0) { "播放页面调用约定已改变" }
                val theme = bodies.singleOrNull { body ->
                    body.markers.any { it.startsWith(THEME) } && body.access and Opcodes.ACC_STATIC != 0 &&
                        body.member.descriptor == "(ZLkotlin/jvm/functions/Function2;${COMPOSER}I)V"
                } ?: error("无法唯一确认播放页面内容容器")
                // Reuse the same Salt theme when replacing the sheet's PlayerScreen call.
                val contentSites = bodies.filter { it.member.owner == page.member.owner }.flatMap { body ->
                    body.calls.filter { it.target == theme.member }.map { body to it }
                }
                require(contentSites.size == 1 && contentSites.single().first.member == page.member &&
                    contentSites.single().second.opcode == Opcodes.INVOKESTATIC) { "播放页面内容调用不唯一" }
                val surface = bodies.marked(SURFACE)
                require(surface.member.owner == caller.member.owner) { "播放页面与主界面不属于同一容器" }
                val glass = bodies.marked(GLASS)
                val glassArgs = Type.getArgumentTypes(glass.member.descriptor)
                require(glass.access and Opcodes.ACC_STATIC != 0 &&
                    Type.getReturnType(glass.member.descriptor) == Type.VOID_TYPE && glassArgs.size == 6 &&
                    glassArgs[0].sort == Type.OBJECT && glassArgs[1] == Type.BOOLEAN_TYPE &&
                    glassArgs[2].sort == Type.OBJECT && glassArgs[3].descriptor == "Lkotlin/jvm/functions/Function2;" &&
                    glassArgs[4].descriptor == COMPOSER && glassArgs[5] == Type.INT_TYPE) { "播放页面玻璃容器签名已改变" }
                val glassSite = bodies.single { body ->
                    body.member.owner == surface.member.owner && body.markers.any { "MainSurfaceContent." in it } &&
                        body.calls.any { it.target == glass.member && it.opcode == Opcodes.INVOKESTATIC }
                }
                // The desktop layout reads its material flag immediately before creating the glass wrapper.
                val glassEnabled = glassSite.calls.takeWhile { it.target != glass.member }.single { call ->
                    call.opcode == Opcodes.INVOKEVIRTUAL && call.target.descriptor == "()Z" &&
                        Type.getArgumentTypes(glassSite.member.descriptor).any {
                            it.descriptor == "L${call.target.owner};"
                        }
                }.target
                val mode = jar.bodies(glassEnabled.owner).single { it.member == glassEnabled }
                require(mode.access and (Opcodes.ACC_STATIC or Opcodes.ACC_ABSTRACT or Opcodes.ACC_NATIVE) == 0) {
                    "播放页玻璃开关不是实例方法"
                }

                // The desktop and touch screens both call FloatPlaybackCover. Its own drawing
                // slot has a unique call site and keeps the original modifiers in the host.
                val cover = bodies.marked(COVER)
                require(cover.member.descriptor == "(ZZ${COMPOSER}II)V")
                val coverContent = cover.calls.single { call ->
                    call.opcode == Opcodes.INVOKESTATIC && call.defaultMask == 0 &&
                        call.target.descriptor == "(Lkotlin/jvm/functions/Function0;ZZZLandroidx/compose/ui/Modifier;${COMPOSER}II)V"
                }.target

                val mini = bodies.marked(MINI)
                val miniArgs = Type.getArgumentTypes(mini.member.descriptor)
                require(mini.access and Opcodes.ACC_STATIC != 0 && Type.getReturnType(mini.member.descriptor) == Type.VOID_TYPE &&
                    miniArgs.size == 8 && miniArgs[0].descriptor == "Lkotlin/jvm/functions/Function0;" &&
                    miniArgs[1].descriptor == "Landroidx/compose/ui/Modifier;" && miniArgs[2] == Type.LONG_TYPE &&
                    miniArgs[3].sort == Type.OBJECT && miniArgs[4].sort == Type.OBJECT &&
                    miniArgs[5].descriptor == COMPOSER && miniArgs.drop(6).all { it == Type.INT_TYPE }) {
                    "迷你播放条签名已改变"
                }
                val miniCalls = bodies.filter { it.member.owner == surface.member.owner }
                    .flatMap { it.calls }.filter { it.target == mini.member }
                require(miniCalls.size == 1 && miniCalls.single().opcode == Opcodes.INVOKESTATIC &&
                    miniCalls.single().defaultMask in listOf(0, 16)) { "主界面迷你播放条调用约定已改变" }
                // MiniPlayer also omits a default argument. Suppress its explicit theme/content
                // slot so the capsule background and all controls disappear together.
                val miniContentSites = bodies.filter { it.member.owner == mini.member.owner }.flatMap { body ->
                    body.calls.filter { it.target == theme.member }.map { body to it }
                }
                require(miniContentSites.size == 1 && miniContentSites.single().first.member == mini.member &&
                    miniContentSites.single().second.opcode == Opcodes.INVOKESTATIC) { "迷你播放条内容调用不唯一" }

                val local = page.calls.map { it.target }.distinct().single { candidate ->
                    candidate.descriptor == LOCAL && listOf(surface, mini).all { body ->
                        body.calls.any { it.target == candidate && it.opcode == Opcodes.INVOKESTATIC }
                    }
                }
                val expanded = surface.calls.filter { it.opcode == Opcodes.INVOKEVIRTUAL &&
                    it.target.owner == SHEET_STATE && it.target.descriptor == "()Z" }
                    .map { it.target }.distinct().singleOrNull() ?: error("无法唯一确认播放页展开状态")
                require(mini.calls.any { it.target == expanded && it.opcode == Opcodes.INVOKEVIRTUAL }) { "迷你播放条展开状态已改变" }
                val stateBodies = jar.getInputStream(requireNotNull(jar.getJarEntry("$SHEET_STATE.class"))).use { read(it.readBytes()) }
                val bottom = stateBodies.single { body -> body.access and Opcodes.ACC_PUBLIC != 0 &&
                    Type.getArgumentTypes(body.member.descriptor).isEmpty() &&
                    Type.getReturnType(body.member.descriptor).sort == Type.OBJECT }.member
                val bottomOwner = Type.getReturnType(bottom.descriptor).internalName
                val bottomBodies = jar.getInputStream(requireNotNull(jar.getJarEntry("$bottomOwner.class"))).use { read(it.readBytes()) }
                val progress = bottomBodies.single { it.member.name == "progress" && it.member.descriptor == "()F" }.member
                require(bodies.any { body -> body.member.owner == surface.member.owner &&
                    body.calls.any { it.target == bottom } && body.calls.any { it.target == progress } }) {
                    "播放页滑动进度来源已改变"
                }
                return NativePlayerTarget(page.member, caller.member.owner, theme.member, listOf(
                    Chrome(coverContent, cover.member.owner),
                    Chrome(theme.member, mini.member.owner),
                ), glassEnabled, glassSite.member, local, expanded, bottom, progress, moreMenu(jar, bodies),
                    pointerSetting(bodies, surface), windowPlayerMount(bodies, glass, glassSite),
                    captionThemeCallers(bodies, theme.member, local, expanded), fullscreenCaption(bodies))
        }

        private fun captionThemeCallers(bodies: List<Body>, theme: Member, sheetLocal: Member,
            expanded: Member): List<Member> {
            fun find(marker: String, usedByCaption: (Body) -> Boolean): Member? {
                val body = bodies.singleOrNull { candidate -> candidate.markers.any { it.startsWith(marker) } }
                    ?: return null
                if (!usedByCaption(body) ||
                    body.calls.count { it.target == theme && it.opcode == Opcodes.INVOKESTATIC } != 1 ||
                    bodies.filter { it.member.owner == body.member.owner }.sumOf { caller ->
                        caller.calls.count { it.target == theme }
                    } != 1) return null
                return body.member
            }
            // The recorder addresses call sites by class. Each must have one theme call.
            return listOfNotNull(
                find(TITLE_BAR) { body -> body.calls.any { it.target == sheetLocal } && body.calls.any { it.target == expanded } },
                find(WINDOW_CAPTIONS) { body ->
                    body.member.owner == "com/moriafly/salt/ui/platform/windows/WindowsSaltWindowFrameKt" &&
                        body.calls.any { it.target == captionThemeFlag }
                },
            )
        }

        private fun fullscreenCaption(bodies: List<Body>): FullscreenCaption? {
            val button = bodies.singleOrNull { body -> body.markers.any { it.startsWith(FULLSCREEN_CAPTION) } }
                ?: return null
            val icon = button.calls.singleOrNull { call ->
                call.opcode == Opcodes.INVOKESTATIC && call.defaultMask == 0 &&
                    call.target.owner == "com/moriafly/salt/ui/IconKt" &&
                    call.target.descriptor == "(Landroidx/compose/ui/graphics/painter/Painter;Ljava/lang/String;" +
                        "Landroidx/compose/ui/Modifier;J${COMPOSER}II)V"
            } ?: return null
            if (bodies.filter { it.member.owner == button.member.owner }.sumOf { body ->
                    body.calls.count { it.target == icon.target }
                } != 1) return null
            return FullscreenCaption(icon.target, button.member)
        }

        private fun windowPlayerMount(bodies: List<Body>, glass: Body, glassSite: Body): WindowPlayerMount {
            val container = bodies.marked(SHEET_SCAFFOLD)
            fun Body.hasBox() = calls.any { it.target.owner == "androidx/compose/foundation/layout/BoxKt" }
            if (!container.hasBox()) {
                // The extracted sheet and our overlay share the full-window Box in PlayerSurfaceGlass.
                val content = bodies.singleOrNull { body ->
                    body.member in glassSite.lambdaTargets && body.calls.any { call ->
                        call.target == container.member && call.opcode == Opcodes.INVOKESTATIC && call.defaultMask == 0
                    }
                }
                require(content != null && glass.hasBox() && glass.calls.any {
                    it.target.owner == "androidx/compose/foundation/layout/SizeKt" &&
                        it.target.name.startsWith("fillMaxSize")
                }) { "无法确认播放页的窗口容器" }
            }
            val scaffold = container.calls.singleOrNull { call ->
                call.opcode == Opcodes.INVOKESTATIC &&
                    call.target.owner == "com/moriafly/salt/ui/BottomSheetScaffoldKt" &&
                    call.target.name.startsWith("BottomSheetScaffold-") &&
                    call.target.descriptor.endsWith("${COMPOSER}II)V")
            }?.target ?: error("无法确认独立播放页挂载点")
            return WindowPlayerMount(scaffold, container.member)
        }

        private fun pointerSetting(bodies: List<Body>, surface: Body): PointerSetting? {
            fun readsSetting(body: Body) = body.calls.any { it.opcode == Opcodes.INVOKEVIRTUAL && it.target == autoHidePointer }
            val window = bodies.singleOrNull { body ->
                body.markers.any { it.startsWith(WINDOW) } && readsSetting(body)
            } ?: return null
            if (!readsSetting(surface)) return null
            return PointerSetting(autoHidePointer, setOf(surface.member, window.member))
        }

        private fun moreMenu(jar: JarFile, bodies: List<Body>): MoreMenu? = runCatching {
            val flyout = bodies.marked(MORE)
            // The builder is an ordinary lambda target. Its original call to Salt UI supplies
            // optional arguments, so Workshop cannot replace the window at that call site.
            val builder = bodies.single { body ->
                body.member.owner == flyout.member.owner &&
                    (body.member.descriptor == LEGACY_MENU_SIGNATURE ||
                        body.member.descriptor == LYRICS_ACTION_MENU_SIGNATURE) &&
                    body.access and Opcodes.ACC_STATIC != 0 &&
                    body.calls.any { it.target.name == "getDesktopLyrics" }
            }.member
            val trackFlow = flyout.calls.single { it.opcode == Opcodes.INVOKEVIRTUAL &&
                it.target.descriptor == "(Ljava/lang/String;)Lkotlinx/coroutines/flow/Flow;" }.target
            val library = flyout.calls.single { it.opcode == Opcodes.INVOKESTATIC &&
                it.target.descriptor == "()L${trackFlow.owner};" }.target
            val mediaId = flyout.calls.single { it.opcode == Opcodes.INVOKEVIRTUAL &&
                it.target.owner == "com/xuncorp/pisces/PiscesMediaItem" &&
                it.target.descriptor == "()Ljava/lang/String;" }.target
            val playerState = flyout.calls.single { it.opcode == Opcodes.INVOKESTATIC &&
                it.target.owner.startsWith("com/xuncorp/pisces/") &&
                it.target.descriptor == "()Lkotlinx/coroutines/flow/StateFlow;" }.target
            val lyricsActionFactory = if (builder.descriptor == LYRICS_ACTION_MENU_SIGNATURE) {
                flyout.calls.single { it.opcode == Opcodes.INVOKESTATIC &&
                    it.target.descriptor == "(${LYRICS_CONTENT}${COMPOSER}I)Lkotlin/jvm/functions/Function1;" }.target
            } else null
            val lyricsActionEnabled = if (builder.descriptor == LYRICS_ACTION_MENU_SIGNATURE) {
                flyout.calls.single { it.opcode == Opcodes.INVOKESTATIC &&
                    it.target.descriptor == "(${LYRICS_CONTENT})Z" }.target
            } else null
            MoreMenu(
                builder,
                artistNames(jar, bodies),
                library,
                trackFlow,
                mediaId,
                playerState,
                lyricsActionFactory,
                lyricsActionEnabled,
            )
        }.onFailure { System.getLogger("SPW").log(System.Logger.Level.WARNING, "播放器更多菜单不可用", it) }.getOrNull()

        private fun artistNames(jar: JarFile, bodies: List<Body>): Member? = runCatching {
            val libraryMenu = bodies.marked(LIBRARY_MENU)
            // Use the library's own performing-artist accessor so separators and artist
            // identities match the destinations users already see in SPW.
            bodies.asSequence().filter { it.member.owner == libraryMenu.member.owner }
                .flatMap { it.calls.asSequence() }
                .filter { it.opcode == Opcodes.INVOKESTATIC && it.target.descriptor == "($TRACK)Ljava/util/List;" }
                .map { it.target }.distinct()
                .single { target ->
                    jar.bodies(target.owner).single { it.member == target }.calls.any {
                        it.target == Member("com/xuncorp/voxzen/data/entity/Track", "getArtist", "()Ljava/lang/String;")
                    }
                }
        }.onFailure { System.getLogger("SPW").log(System.Logger.Level.WARNING, "播放器歌手导航不可用", it) }.getOrNull()

        private fun List<Body>.marked(marker: String): Body =
            singleOrNull { body -> body.markers.any { it.startsWith(marker) } } ?: error("无法唯一确认原生页面组件：$marker")

        private fun JarFile.bodies(owner: String): List<Body> =
            getInputStream(requireNotNull(getJarEntry("$owner.class"))).use { read(it.readBytes()) }

        private fun read(bytes: ByteArray): List<Body> {
            val reader = ClassReader(bytes)
            val bodies = mutableListOf<Body>()
            reader.accept(object : ClassVisitor(Opcodes.ASM9) {
                override fun visitMethod(access: Int, name: String, descriptor: String,
                    signature: String?, exceptions: Array<out String>?): MethodVisitor {
                    val markers = mutableListOf<String>()
                    val calls = mutableListOf<Call>()
                    val lambdaTargets = mutableListOf<Member>()
                    bodies += Body(Member(reader.className, name, descriptor), access, markers, calls, lambdaTargets)
                    return object : ComposeCallVisitor() {
                        override fun visitLdcInsn(value: Any?) {
                            super.visitLdcInsn(value)
                            if (value is String) markers += value
                        }
                        override fun visitMethodInsn(opcode: Int, owner: String, name: String, descriptor: String, isInterface: Boolean) {
                            calls += Call(Member(owner, name, descriptor), opcode, constant)
                            constant = null
                        }
                        override fun visitInvokeDynamicInsn(name: String, descriptor: String, bootstrap: Handle,
                            vararg arguments: Any?) {
                            if (bootstrap.owner == "java/lang/invoke/LambdaMetafactory") {
                                val target = arguments.getOrNull(1) as? Handle
                                if (target?.tag == Opcodes.H_INVOKESTATIC)
                                    lambdaTargets += Member(target.owner, target.name, target.desc)
                            }
                            constant = null
                        }
                    }
                }
            }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
            return bodies
        }
    }
}
