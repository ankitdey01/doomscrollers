package app.doomscrollers

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private val pixel = FontFamily(Font(R.font.jersey10))

@Composable
internal fun Home(
    settings: Settings,
    active: Boolean,
    status: String?,
    select: (Pet) -> Unit,
    swipe: (Int) -> Unit,
    openSettings: () -> Unit,
    sessionAction: () -> Unit,
) {
    val pet = settings.pet
    val models = LocalContext.current.app.models
    val tiny = models.tiny
    val model = tiny.state.collectAsStateWithLifecycle().value
    val ready = model == ModelState.Installed ||
        (settings.speech.small && models.small.state.collectAsStateWithLifecycle().value == ModelState.Installed)
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
        val height = maxHeight
        Column(
            Modifier.widthIn(max = 500.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = height).padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.app_name), Modifier.weight(1f).semantics { heading() },
                    fontFamily = pixel, fontSize = 38.sp, lineHeight = 38.sp,
                )
                val gear = remember { MutableInteractionSource() }
                IconButton(
                    onClick = openSettings,
                    interactionSource = gear,
                    modifier = Modifier.pressScale(gear, settings.reduceMotion),
                ) {
                    Icon(painterResource(R.drawable.ic_gear), stringResource(R.string.settings))
                }
            }
            if (!active && (!ready || model is ModelState.Downloading || model == ModelState.Canceling)) {
                TinySetup(model, tiny::download, tiny::cancel)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Preview(settings, swipe)
                Text(pet.name, fontFamily = pixel, fontSize = 46.sp, lineHeight = 48.sp)
                Spacer(Modifier.height(32.dp))
                Selector(settings, select)
            }
            if (active || ready) Column(Modifier.padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (status != null) {
                    Text(
                        status, Modifier.padding(bottom = 12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                val button = remember { MutableInteractionSource() }
                Button(
                    onClick = sessionAction,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp)
                        .pressScale(button, settings.reduceMotion),
                    interactionSource = button,
                ) {
                    Icon(painterResource(if (active) R.drawable.ic_stop else R.drawable.ic_mic), null)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        stringResource(if (active) R.string.stop else R.string.start),
                        fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun TinySetup(state: ModelState, download: () -> Unit, cancel: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(top = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (state) {
            ModelState.Checking -> Text("Checking speech model…")
            ModelState.Canceling -> Text("Canceling download…")
            is ModelState.Downloading -> {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloading Tiny", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    Text("${state.percent}%")
                }
                LinearProgressIndicator(progress = { state.percent / 100f }, modifier = Modifier.fillMaxWidth())
                Hint("One-time speech model download · 45.4 MB from Moonshine. Works offline once installed.")
                TextButton(onClick = cancel, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Text("Cancel download")
                }
            }
            ModelState.Failed, ModelState.Absent -> {
                val failed = state == ModelState.Failed
                Text(
                    if (failed) "Tiny isn’t installed. Check your connection and free space."
                    else "Download Tiny once to use voice commands offline.",
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Button(onClick = download, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                    Text(if (failed) "Retry download · 45.4 MB" else "Download Tiny · 45.4 MB")
                }
            }
            ModelState.Installed -> Unit
        }
    }
}

@Composable
private fun Preview(settings: Settings, swipe: (Int) -> Unit) {
    val pet = settings.pet
    var pressed by remember(pet) { mutableStateOf(false) }
    var reaction by remember { mutableIntStateOf(0) }
    var lastPet by remember { mutableStateOf(pet) }
    var happy by remember { mutableStateOf(false) }
    val onSwipe by rememberUpdatedState(swipe)
    LaunchedEffect(pet, reaction) {
        if (pet != lastPet || reaction != 0) {
            lastPet = pet
            happy = true
            delay(600)
            happy = false
        }
    }
    val pose = when {
        pressed -> Pose.PRESSED
        happy -> Pose.HAPPY
        else -> Pose.IDLE
    }
    val label = stringResource(R.string.preview, pet.name)
    val tap = stringResource(R.string.react, pet.name)
    val scale = pressSize(pressed, settings.reduceMotion)
    Box(
        Modifier.widthIn(max = 302.dp).fillMaxWidth().aspectRatio(1f).semantics {
            contentDescription = label
            onClick(tap) {
                reaction++
                true
            }
        }.pointerInput(pet) {
            detectTapGestures(
                onPress = {
                    pressed = true
                    try { tryAwaitRelease() } finally { pressed = false }
                },
                onLongPress = {},
                onTap = { reaction++ },
            )
        }.pointerInput(pet) {
            var distance = 0f
            detectHorizontalDragGestures(
                onDragStart = { distance = 0f },
                onHorizontalDrag = { _, amount -> distance += amount },
                onDragEnd = {
                    when {
                        distance > 36.dp.toPx() -> onSwipe(-1)
                        distance < -36.dp.toPx() -> onSwipe(1)
                    }
                },
            )
        },
    ) {
        PetSprite(pet, pose, !settings.reduceMotion, Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
        })
    }
}

@Composable
private fun Selector(settings: Settings, select: (Pet) -> Unit) {
    val assets = LocalContext.current.assets
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val size = (maxWidth / Pet.entries.size).coerceIn(48.dp, 68.dp)
        Row(Modifier.selectableGroup().horizontalScroll(rememberScrollState())) {
            for (pet in Pet.entries) {
                val bitmap by produceState<ImageBitmap?>(null, pet) {
                    value = PetArt.thumbnail(assets, pet).asImageBitmap()
                }
                val selected = settings.pet == pet
                val shape = RoundedCornerShape(14.dp)
                val interaction = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(size).pressScale(interaction, settings.reduceMotion)
                        .clip(shape).then(if (selected) Modifier.border(2.dp, Color.White, shape) else Modifier)
                        .semantics { contentDescription = pet.name }
                        .selectable(selected, interaction, ripple(), role = Role.RadioButton) { select(pet) },
                ) {
                    bitmap?.let {
                        Image(it, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.None)
                    }
                }
            }
        }
    }
}

@Composable
private fun pressSize(pressed: Boolean, reduced: Boolean) = animateFloatAsState(
    targetValue = if (pressed && !reduced) 0.96f else 1f,
    animationSpec = if (reduced) snap() else tween(150, easing = LinearOutSlowInEasing),
    label = "Press",
)

@Composable
private fun Modifier.pressScale(interaction: MutableInteractionSource, reduced: Boolean): Modifier {
    val scale = pressSize(interaction.collectIsPressedAsState().value, reduced)
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}
