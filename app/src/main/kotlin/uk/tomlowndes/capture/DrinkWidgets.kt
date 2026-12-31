package uk.tomlowndes.capture

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** The first three drinks and today's counts, and the one just added while Undo is offered. */
data class WidgetDrinks(val hasVault: Boolean, val drinks: List<Pair<Drink, Int>>, val added: Drink? = null, val error: String? = null)

/** The Drinks widget (drinks-v1): shared loading and refresh. */
object DrinkWidgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val state = MutableStateFlow<WidgetDrinks?>(null)

    internal fun load(ctx: Context, added: String? = null): WidgetDrinks {
        val uri = AppPrefs(ctx).vault ?: return WidgetDrinks(false, emptyList())
        return runCatching {
            val note = Habits.load(appVault(ctx, uri))
            val today = LocalDate.now()
            val all = note.drinks.drinks
            WidgetDrinks(true, all.take(3).map { it to Drinks.count(note, it, today) }, all.firstOrNull { it.name == added })
        }.getOrElse { WidgetDrinks(true, emptyList(), error = "Couldn't read your drinks") }
    }

    suspend fun refresh(ctx: Context, added: String? = null) {
        val app = ctx.applicationContext
        state.value = withContext(Dispatchers.IO) { load(app, added) }
        DrinkWidget().updateAll(app)
    }

    /** Fire-and-forget refresh after a drink is added or the list changes in the app. */
    fun changed(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { runCatching { refresh(app) } }
    }

    internal fun open(ctx: Context) =
        Intent(ctx, MainActivity::class.java).putExtra("tab", "DRINKS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

private fun cp(c: Color) = ColorProvider(c)
private val DrinkKey = ActionParameters.Key<String>("drink")

class DrinkWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        DrinkWidgets.state.value = withContext(Dispatchers.IO) { DrinkWidgets.load(context.applicationContext) }
        provideContent { val d by DrinkWidgets.state.collectAsState(); DrinkContent(context, d) }
    }
}

class DrinkWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = DrinkWidget() }

@Composable
private fun DrinkContent(ctx: Context, d: WidgetDrinks?) {
    val open = actionStartActivity(DrinkWidgets.open(ctx))
    Column(GlanceModifier.fillMaxSize().cornerRadius(20.dp).background(Bg).padding(10.dp)) {
        val added = d?.added
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (added == null) "DRINKS · today" else "${added.name} added", maxLines = 1,
                style = TextStyle(color = cp(Muted), fontSize = TextCaption, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.defaultWeight().clickable(open))
            if (added != null) Text("Undo", style = TextStyle(color = cp(Primary), fontSize = TextSmall, fontWeight = FontWeight.Bold),
                modifier = GlanceModifier.padding(horizontal = 8.dp).clickable(actionRunCallback<DrinkUndoAction>(actionParametersOf(DrinkKey to added.name))))
        }
        Spacer(GlanceModifier.height(6.dp))
        when {
            d == null -> Text("Loading…", style = TextStyle(color = cp(Muted), fontSize = TextSmall))
            !d.hasVault -> Text("Open Flight Deck to pick your vault", style = TextStyle(color = cp(Muted), fontSize = TextSmall), modifier = GlanceModifier.clickable(open))
            d.error != null -> Text(d.error, style = TextStyle(color = cp(Muted), fontSize = TextSmall), modifier = GlanceModifier.clickable(open))
            else -> Row(GlanceModifier.fillMaxWidth()) {
                d.drinks.forEachIndexed { i, (drink, count) ->
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    Column(
                        GlanceModifier.defaultWeight().cornerRadius(14.dp).background(Surface2).padding(vertical = 6.dp)
                            .clickable(actionRunCallback<DrinkAddAction>(actionParametersOf(DrinkKey to drink.name))),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("${drink.emoji} $count".trim(), maxLines = 1, style = TextStyle(color = cp(TextMain), fontSize = TextTitle, fontWeight = FontWeight.Bold))
                        Text(drink.name, maxLines = 1, style = TextStyle(color = cp(Muted), fontSize = TextCaption))
                    }
                }
            }
        }
    }
}

/** Adds (or takes back) one of the named drink for today. */
private suspend fun change(context: Context, name: String, by: Int): Boolean {
    val app = context.applicationContext
    val uri = AppPrefs(app).vault ?: return false
    return withContext(Dispatchers.IO) {
        runCatching {
            val v = appVault(app, uri)
            val drink = Habits.load(v).drinks.drinks.first { it.name == name }
            Drinks.add(v, LocalDate.now(), drink, by)
        }.isSuccess
    }
}

class DrinkAddAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val name = parameters[DrinkKey] ?: return
        if (!change(context, name, 1)) { DrinkWidgets.refresh(context); return }
        DrinkWidgets.refresh(context, added = name)
        // Kept short: a widget action only has a few seconds to run.
        delay(5000)
        if (DrinkWidgets.state.value?.added?.name == name) DrinkWidgets.refresh(context)
    }
}

class DrinkUndoAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        change(context, parameters[DrinkKey] ?: return, -1)
        DrinkWidgets.refresh(context)
    }
}
