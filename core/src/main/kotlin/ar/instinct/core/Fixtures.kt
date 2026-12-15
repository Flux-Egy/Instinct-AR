package ar.instinct.core

/**
 * Fixed scenes used by the desktop preview and by the app's screenshot mode, so both show the same
 * content state. Panel sizes are the measured defaults from docs/UI-SPEC.md section 9.
 */
object Fixtures {

    /**
     * The live launcher. The palm button sits beside the lower left of the frame: without hand
     * tracking there is no palm heel to follow, so it holds a fixed place instead of vanishing.
     */
    val launcher = Scene(
        launcher = LauncherState(
            pageIndex = 0,
            alpha = 1f,
            palm = PalmButton(cx = 150f, cy = 690f, launcherOpen = true)
        )
    )

    val launcherPalm = Scene(
        launcher = LauncherState(pageIndex = 0, alpha = 1f, palm = PalmButton(cx = 150f, cy = 690f, launcherOpen = true))
    )

    val launcherPageTwo = Scene(launcher = LauncherState(pageIndex = 1, alpha = 1f))

    val panels = Scene(
        panels = listOf(
            Panel(
                id = "video", kind = PanelKind.WEB,
                centerX = 288f, centerY = 430f,
                width = 520f, height = 320f,
                focused = true, curved = true, barActive = true, progress = 0.42f
            ),
            Panel(
                id = "side", kind = PanelKind.IMAGE,
                centerX = 30f, centerY = 320f,
                width = 210f, height = 150f,
                focused = false, showBracket = false
            )
        )
    )

    val dwell = Scene(
        panels = listOf(
            Panel(
                id = "video", kind = PanelKind.VIDEO,
                centerX = 288f, centerY = 430f,
                width = 330f, height = 480f,
                focused = true, barActive = true, progress = 0.5f
            )
        ),
        cursor = CursorState(visible = true, dwellProgress = 0.38f, targetActive = true)
    )

    val hand = Scene(
        panels = listOf(
            Panel(
                id = "video", kind = PanelKind.VIDEO,
                centerX = 288f, centerY = 420f,
                width = 300f, height = 420f,
                focused = true, barActive = true, handleGrabbed = true, progress = 0.5f
            )
        ),
        hand = HandState.referencePinchHand(330f, 640f, 0.95f)
    )

    val web = Scene(
        panels = listOf(
            Panel(
                id = "web", kind = PanelKind.WEB,
                centerX = 288f, centerY = 520f,
                width = 520f, height = 300f,
                focused = true, curved = true, pillBelow = true
            )
        )
    )

    val envMenu = Scene(envMenu = true, envSelected = Environments.indexOf("cinema"))

    val hud = Scene(
        hud = HudState(
            hintLines = listOf("اجمع ثلاثة أضواء، ثم ابحث عن الباب", "الخروج"),
            counter = "الأضواء: 0 من 3",
            progress = 0.45f
        )
    )

    val vr = Scene(launcher = LauncherState(pageIndex = 0), vrMode = true)

    // ---------------------------------------------------------------- desktop windows

    /** The browser window a capture opens: a page, a tab strip, and the dark pill above it. */
    fun browserWindow(z: Int = 2) = Window(
        id = "browser",
        kind = WindowKind.WEB,
        title = "المتصفح",
        centerX = 288f,
        centerY = 600f,
        width = 500f,
        height = 285f,
        z = z,
        appId = "browser",
        // A page that ships in the APK, not a live domain: the tilt captures have to contain a painted
        // page every run, and a runner without a route to example.com made them contain an empty frame.
        contentUrl = "file:///android_asset/pages/scroll.html",
        tabs = listOf("جوجل", "الأخبار", "فيديو"),
        selectedTab = 0
    )

    /** A clip window behind the browser: portrait, with a control bar in its bottom slot. */
    fun videoWindow(z: Int = 1) = Window(
        id = "clip",
        kind = WindowKind.VIDEO,
        title = "فيديو",
        centerX = 150f,
        centerY = 200f,
        width = 296f,
        height = 232f,
        z = z,
        appId = "video",
        controlBar = true,
        progress = 0.4f
    )

    val desktop = Scene(desktop = Desktop(listOf(browserWindow(z = 1))))

    val desktopTwo = Scene(desktop = Desktop(listOf(videoWindow(z = 1), browserWindow(z = 2))))

    /** The same two windows in the light title-bar chrome, for the side-by-side capture. */
    val desktopLight = Scene(
        desktop = Desktop(listOf(videoWindow(z = 1), browserWindow(z = 2))),
        chrome = LightBarChrome
    )

    val all: Map<String, Scene> = linkedMapOf(
        "launcher" to launcher,
        "launcher-palm" to launcherPalm,
        "launcher-page2" to launcherPageTwo,
        "panels" to panels,
        "dwell" to dwell,
        "hand" to hand,
        "web" to web,
        "env" to envMenu,
        "hud" to hud,
        "vr" to vr,
        "desktop" to desktop,
        "desktop-two" to desktopTwo,
        "desktop-light" to desktopLight
    )

    fun byName(name: String?): Scene = all[name] ?: launcher
}

/**
 * Shifts panels and windows sideways as the head turns, so a turn moves the world rather than the
 * interface. Windows are anchored to the room the same way the reference's panels are (07 00:19).
 */
fun Scene.withYawDegrees(yawDeg: Float, pixelsPerDegree: Float = 5f): Scene {
    if (panels.isEmpty() && desktop == null) return this
    val dx = -yawDeg * pixelsPerDegree
    val movedDesktop = desktop?.let { d ->
        Desktop(d.windows.map { it.copy(centerX = it.centerX + dx) })
    }
    return copy(
        panels = panels.map { it.copy(centerX = it.centerX + dx) },
        desktop = movedDesktop
    )
}
