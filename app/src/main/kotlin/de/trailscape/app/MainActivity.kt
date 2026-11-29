package de.trailscape.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModelProvider
import de.trailscape.app.feedback.CrashReportPrompt
import de.trailscape.app.health.HealthPermissionRequester
import de.trailscape.app.i18n.AppLocale
import de.trailscape.app.reminder.EXTRA_OPEN_TODAY
import de.trailscape.app.ui.AppTab
import de.trailscape.app.ui.AppViewModel
import de.trailscape.app.ui.TrailscapeApp
import de.trailscape.app.ui.theme.TrailscapeTheme
import de.trailscape.app.ui.training.PlanRecipeImportHost
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : FragmentActivity(), org.godotengine.godot.GodotHost {

    private var godotInstance: org.godotengine.godot.Godot? = null

    override fun getActivity(): android.app.Activity = this

    override fun getGodot(): org.godotengine.godot.Godot? = godotInstance

    internal fun attachGodot(godot: org.godotengine.godot.Godot?) {
        godotInstance = godot
    }

    override fun getCommandLine(): MutableList<String> = mutableListOf(
        "--path",
        "godot",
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
        AppLocale.refresh(this)
        showTodayIfRequested(intent)
        importIfRequested(intent)
        planRecipeIfRequested(intent)
        challengesIfRequested(intent)
        roomInviteIfRequested(intent)
        setContent {
            TrailscapeTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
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

    /**
     * Die App laeuft schon und wird von einer Erinnerung nach vorne geholt.
     * `setIntent` ist noetig, damit spaetere Zugriffe auf [getIntent] den
     * neuen Intent sehen und nicht den vom Kaltstart.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showTodayIfRequested(intent)
        importIfRequested(intent)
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
     * Ein Einladungslink zu einem Raum wurde von aussen geoeffnet
     * ([de.trailscape.app.room.RoomInviteActivity]): zum Tab „Indoor", Segment
     * „Gemeinsam", mit dem Dialog „Raum beitreten". Verbunden wird erst nach
     * der Bestaetigung dort. Das Extra wird entfernt, damit eine Drehung nichts
     * doppelt tut.
     */
    private fun roomInviteIfRequested(intent: Intent?) {
        val link = intent?.getStringExtra(de.trailscape.app.room.EXTRA_ROOM_INVITE) ?: return
        intent?.removeExtra(de.trailscape.app.room.EXTRA_ROOM_INVITE)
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
