package de.trailscape.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import de.trailscape.app.feedback.CrashReportPrompt
import de.trailscape.app.health.HealthPermissionRequester
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.indoor.background.IndoorRideHost
import de.trailscape.app.indoor.background.IndoorRideService
import de.trailscape.app.reminder.EXTRA_OPEN_TODAY
import de.trailscape.app.ui.AppTab
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.IndoorDestination
import de.trailscape.app.ui.TrailscapeApp
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.training.PlanRecipeImportHost
import de.trailscape.app.wear.WearTourEingang
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity(), org.godotengine.godot.GodotHost {

    private var godotInstance: org.godotengine.godot.Godot? = null
    private var godotHostContainer: android.widget.FrameLayout? = null
    private var godotFragmentRef: org.godotengine.godot.GodotFragment? = null
    private var godotSurfaceOwner: Any? = null
    private var isGodotGarageMode: Boolean = false
    internal var isGodotVisible by androidx.compose.runtime.mutableStateOf(false)
        private set
    private var isDarkMode by androidx.compose.runtime.mutableStateOf(false)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        isDarkMode = (newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    override fun setRequestedOrientation(requestedOrientation: Int) {
        // Im Garagen-Studio-Modus darf Godot nicht beim ersten Start ins Querformat zwingen.
        if (isGodotGarageMode) return
        super.setRequestedOrientation(requestedOrientation)
    }

    override fun getActivity(): android.app.Activity = this

    override fun getGodot(): org.godotengine.godot.Godot? = godotInstance

    internal fun attachGodot(godot: org.godotengine.godot.Godot?) {
        godotInstance = godot
    }

    private fun findGodotFragment(): org.godotengine.godot.GodotFragment? =
        godotFragmentRef
            ?: (supportFragmentManager.findFragmentByTag(GODOT_FRAGMENT_TAG) as? org.godotengine.godot.GodotFragment)
                ?.also { godotFragmentRef = it }

    private fun resumeAttachedGodot(frag: org.godotengine.godot.GodotFragment) {
        val godot = frag.godot
        attachGodot(godot)
        if (godot != null && godot.isInitialized()) {
            runCatching { godot.onStart(frag) }
            runCatching { godot.onResume(frag) }
        }
    }

    private fun pauseAttachedGodot(frag: org.godotengine.godot.GodotFragment) {
        val godot = frag.godot
        if (godot != null && godot.isInitialized()) {
            runCatching { godot.onPause(frag) }
        }
    }

    /**
     * Zeigt die dauerhaft im Fenster eingehaengte Godot-4-Ebene hinter dem
     * Compose-HUD. Da die `GLSurfaceView` nie aus dem Fenster entfernt wird,
     * startet sie bei Fahrt #2, #3 ... sofort wieder ohne schwarzes Bild.
     */
    internal fun showGodotWorld(garageMode: Boolean = false, surfaceOwner: Any? = null) {
        if (isFinishing || isDestroyed) return
        godotSurfaceOwner = surfaceOwner
        isGodotGarageMode = garageMode
        val container = godotHostContainer ?: return
        container.visibility = android.view.View.VISIBLE
        isGodotVisible = true
        val existing = findGodotFragment()
        if (existing != null) {
            resumeAttachedGodot(existing)
            return
        }
        container.post {
            if (!isGodotVisible || isFinishing || isDestroyed) return@post
            runCatching {
                val already = findGodotFragment()
                if (already != null) {
                    resumeAttachedGodot(already)
                    return@runCatching
                }
                val fm = supportFragmentManager
                if (!fm.isDestroyed && !fm.isStateSaved) {
                    val created = org.godotengine.godot.GodotFragment()
                    fm.beginTransaction()
                        .replace(GODOT_CONTAINER_ID, created, GODOT_FRAGMENT_TAG)
                        .commitAllowingStateLoss()
                    fm.executePendingTransactions()
                    godotFragmentRef = created
                    attachGodot(created.godot)
                }
            }.onFailure { err ->
                de.trailscape.app.indoor.godot.GodotWorldBridge.onFailure(
                    "INTERNAL",
                    "Godot init failed: ${err.message ?: err.javaClass.simpleName}",
                )
            }
        }
    }

    internal fun hideGodotWorld(surfaceOwner: Any? = null) {
        if (surfaceOwner != null && godotSurfaceOwner != null && godotSurfaceOwner !== surfaceOwner) {
            return
        }
        godotSurfaceOwner = null
        isGodotVisible = false
        isGodotGarageMode = false
        findGodotFragment()?.let(::pauseAttachedGodot)
        godotHostContainer?.visibility = android.view.View.INVISIBLE
        // Godot setzt beim Start oft Landscape-Lock — beim Verlassen der 3D-Fahrt
        // wieder freigeben, damit die App normal ins Hochformat drehen kann.
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    companion object {
        private const val GODOT_FRAGMENT_TAG = "trailscape_godot_singleton"
        private const val GODOT_CONTAINER_ID = 0x54534744 // "TSGD"
    }

    override fun getCommandLine(): MutableList<String> = mutableListOf(
        "--rendering-driver",
        "opengl3",
    )

    override fun getHostPlugins(godot: org.godotengine.godot.Godot): MutableSet<org.godotengine.godot.plugin.GodotPlugin> =
        mutableSetOf(de.trailscape.app.indoor.godot.TrailscapeGodotPlugin(godot))

    /**
     * Registriert den Health-Connect-Berechtigungsdialog.
     *
     * Bewusst als Feld: Der Feldinitialisierer laeuft noch im Konstruktor,
     * `registerForActivityResult` wirft dagegen, sobald die Activity gestartet
     * ist. Der Requester meldet sich selbst beim
     * [de.trailscape.app.health.HealthPermissionHub] an und beim Zerstoeren
     * wieder ab; benutzt wird er vom `HealthConnectGateway`, das die Activity
     * seinerseits nicht kennt.
     */
    @Suppress("unused")
    private val healthPermissionRequester = HealthPermissionRequester(this)

    /**
     * Setzt die App-Sprache als reines Locale-Delta, bevor irgendeine
     * Ressource gelesen wird (siehe [AppLocale]).
     */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(newBase)
        AppLocale.overrideConfiguration(newBase)?.let(::applyOverrideConfiguration)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        isDarkMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        AppLocale.refresh(this)
        showTodayIfRequested(intent)
        importIfRequested(intent)
        openIndoorIfRequested(intent, appStart = savedInstanceState == null)
        collectSavedRides()
        planRecipeIfRequested(intent)
        challengesIfRequested(intent)
        roomInviteIfRequested(intent)
        val root = android.widget.FrameLayout(this)
        val godotLayer = android.widget.FrameLayout(this).apply {
            id = GODOT_CONTAINER_ID
            visibility = android.view.View.INVISIBLE
        }
        godotHostContainer = godotLayer
        val composeLayer = androidx.compose.ui.platform.ComposeView(this).apply {
            setContent {
                TrailscapeTheme(darkTheme = isDarkMode) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = if (isGodotVisible) {
                            androidx.compose.ui.graphics.Color.Transparent
                        } else {
                            androidx.compose.material3.MaterialTheme.colorScheme.background
                        },
                    ) {
                        TrailscapeApp()
                        // Liegt neben der Navigationshuelle, nicht darin: Der
                        // Absturz-Dialog gehoert der Activity (siehe
                        // Zustaendigkeits-KDoc in ui/TrailscapeApp.kt). Ein
                        // AlertDialog zeichnet in ein eigenes Fenster und belegt
                        // im Layout keinen Platz; ohne liegengebliebenen Bericht
                        // gibt dieses Composable gar nichts aus.
                        CrashReportPrompt()
                        // Vorschau und Bestaetigung geoeffneter Plan-Rezepte
                        // (siehe PlanRecipeImportActivity); ohne offenes Rezept
                        // gibt dieses Composable nichts aus.
                        PlanRecipeImportHost(viewModel())
                    }
                }
            }
        }
        root.addView(
            godotLayer,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        root.addView(
            composeLayer,
            android.widget.FrameLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(root)
    }

    /**
     * Die App laeuft schon und wird von einer Erinnerung nach vorne geholt.
     * `setIntent` ist noetig, damit spaetere Zugriffe auf [getIntent] den
     * neuen Intent sehen und nicht den vom Kaltstart.
     */
    override fun onResume() {
        super.onResume()
        if (isGodotVisible) {
            godotHostContainer?.visibility = android.view.View.VISIBLE
            godotHostContainer?.requestLayout()
        }
    }

    /**
     * `FragmentActivity` setzt angehaengte Fragments erst in `onPostResume()` fort.
     * Wenn Godot gerade versteckt ist (`!isGodotVisible`), wuerde das `GodotFragment`
     * beim Rueckkehr aus dem Hintergrund sonst unsichtbar im GL-Thread weiterrendern.
     */
    override fun onPostResume() {
        super.onPostResume()
        if (!isGodotVisible) {
            findGodotFragment()?.let(::pauseAttachedGodot)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        godotSurfaceOwner = null
        godotInstance = null
        godotFragmentRef = null
        godotHostContainer = null
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showTodayIfRequested(intent)
        importIfRequested(intent)
        openIndoorIfRequested(intent, appStart = false)
        planRecipeIfRequested(intent)
        challengesIfRequested(intent)
        roomInviteIfRequested(intent)
    }

    /**
     * „Trailscape öffnen" nach dem Speichern einer Herausforderung von aussen
     * ([de.trailscape.app.challenge.ChallengeImportActivity]): gleich zum
     * Segment „Herausforderungen" im Tab „Indoor". Das Extra wird entfernt,
     * damit eine Drehung nichts doppelt tut.
     */
    private fun challengesIfRequested(intent: Intent?) {
        if (intent?.getBooleanExtra(de.trailscape.app.challenge.EXTRA_OPEN_CHALLENGES, false) != true) return
        intent.removeExtra(de.trailscape.app.challenge.EXTRA_OPEN_CHALLENGES)
        ViewModelProvider(this)[AppViewModel::class.java].requestChallenges()
    }

    /**
     * Zurueck in die laufende Indoor-Fahrt (docs/indoor/hintergrund.md): aus
     * der Benachrichtigung des [IndoorRideService] und beim App-Start, wenn
     * im Hintergrund noch eine Fahrt laeuft. Ohne Fahrt fuehrt das Extra auf
     * die Indoor-Startseite (z. B. nach „Fahrt gespeichert"). Touren, die
     * ohne Oberflaeche gespeichert wurden, landen ueber [IndoorRideHost.savedRides]
     * in der Tourenliste.
     */
    private fun openIndoorIfRequested(intent: Intent?, appStart: Boolean) {
        val host = IndoorRideHost.shared
        val requested = intent?.getBooleanExtra(IndoorRideService.EXTRA_OPEN_INDOOR, false) == true
        if (requested) intent.removeExtra(IndoorRideService.EXTRA_OPEN_INDOOR)
        if (requested || (appStart && host.isRiding)) {
            ViewModelProvider(this)[AppViewModel::class.java].requestIndoor(IndoorDestination.FLOW)
        }
    }

    /** Je Activity-Instanz (auch nach einer Drehung): ohne Oberflaeche gespeicherte Indoor- und Uhr-Touren nachladen. */
    private fun collectSavedRides() {
        val appViewModel = ViewModelProvider(this)[AppViewModel::class.java]
        lifecycleScope.launch { IndoorRideHost.shared.savedRides.collect { appViewModel.onIndoorRideSaved(it) } }
        lifecycleScope.launch { WearTourEingang.shared.savedRides.collect { appViewModel.onWatchRideSaved() } }
        lifecycleScope.launch { WearTourEingang.shared.bestandGeaendert.collect { appViewModel.onWatchRideSaved() } }
    }

    /**
     * Ein Einladungslink zu einem Raum wurde von aussen geoeffnet
     * ([de.trailscape.app.room.RoomInviteActivity]): zum Tab „Indoor", Segment
     * „Gemeinsam", mit dem Dialog „Raum beitreten". Verbunden wird erst nach
     * der Bestaetigung dort. Das Extra wird entfernt, damit eine Drehung nichts
     * doppelt tut.
     */
    private fun roomInviteIfRequested(intent: Intent?) {
        val link = intent?.getStringExtra(de.trailscape.app.room.EXTRA_ROOM_INVITE) ?: return
        intent.removeExtra(de.trailscape.app.room.EXTRA_ROOM_INVITE)
        ViewModelProvider(this)[AppViewModel::class.java].requestRoom(link)
    }

    /**
     * Die [PlanRecipeImportActivity] hat ein Plan-Rezept gelesen und in
     * [de.trailscape.app.ui.training.PendingPlanRecipe] abgelegt. Hier geht es
     * nur zur Sicht „Plan" (Tab „Indoor"); die Vorschau zeigt der Host im
     * Compose-Inhalt.
     * Das Extra wird entfernt, damit eine Drehung nichts doppelt tut.
     */
    private fun planRecipeIfRequested(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_PLAN_RECIPE_PENDING, false) != true) return
        intent.removeExtra(EXTRA_PLAN_RECIPE_PENDING)
        ViewModelProvider(this)[AppViewModel::class.java].requestPlan()
    }

    /**
     * Die [ImportActivity] hat geteilte bzw. geoeffnete Dateien eingelesen und
     * in [PendingImports] abgelegt — hier gehen sie an das [AppViewModel], das
     * importiert und in den Verlauf springt.
     *
     * [PendingImports.take] leert die Ablage, und das Extra wird entfernt:
     * Eine Drehung oder die Wiederherstellung nach einem Prozesstod ruft
     * `onCreate` mit demselben Intent erneut auf und darf nicht noch einmal
     * importieren.
     */
    private fun importIfRequested(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_IMPORT_PENDING, false) != true) return
        intent.removeExtra(EXTRA_IMPORT_PENDING)
        val files = PendingImports.take()
        if (files.isEmpty()) return
        ViewModelProvider(this)[AppViewModel::class.java].importActivityFiles(files, openInHistory = true)
    }

    /**
     * Tippen auf eine Erinnerung soll den „Heute"-Tab zeigen — auch dann, wenn
     * die App zuletzt auf einem anderen Tab stand (siehe
     * [de.trailscape.app.reminder.ReminderNotifications]).
     *
     * Umgesetzt ueber denselben Weg, den auch die Screens untereinander
     * benutzen: eine Bitte an die Navigationshuelle
     * ([AppViewModel.requestTab]), die `TrailscapeApp()` beobachtet. Das
     * [AppViewModel] wird hier ueber die Activity als Store-Owner geholt —
     * dieselbe Instanz, die `viewModel()` in der Komposition liefert, kein
     * zweites Exemplar.
     */
    private fun showTodayIfRequested(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_TODAY, false) != true) return
        ViewModelProvider(this)[AppViewModel::class.java].requestTab(AppTab.HOME)
    }
}
