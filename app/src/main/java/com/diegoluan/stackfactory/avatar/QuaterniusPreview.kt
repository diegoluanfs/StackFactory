package com.diegoluan.stackfactory.avatar

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.material3.TextButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Slider
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private data class RenderedAvatarFrame(val bitmap: ImageBitmap, val yaw: Float, val zoom: Float)

/** Opt-in preview: no effects on equipped items, balance, ads or the gameplay renderer. */
@Composable
internal fun QuaterniusPreview(outfit: Map<AvatarSlot, AvatarItem>, yaw: Float, onYawChange: (Float) -> Unit = {}) {
    var zoom by rememberSaveable { mutableFloatStateOf(1f) }
    val currentYaw by rememberUpdatedState(yaw)
    val updateYaw by rememberUpdatedState(onYawChange)
    val assets = LocalContext.current.applicationContext.assets
    val paths = remember(outfit) { QuaterniusMesh.assetPaths(outfit) }
    val scene = outfit[AvatarSlot.SCENE] ?: AvatarCatalog.default(AvatarSlot.SCENE)
    var parts by remember(paths) { mutableStateOf<List<QuaterniusPart>?>(null) }
    var loadError by remember(paths) { mutableStateOf(false) }
    LaunchedEffect(paths) {
        try { parts = withContext(Dispatchers.IO) { paths.map { QuaterniusMesh.read(assets.open(it)) } } }
        catch(e: CancellationException) { throw e }
        catch(e: Exception) { loadError = true }
    }
    val accessory = outfit[AvatarSlot.ACCESSORY] ?: AvatarCatalog.default(AvatarSlot.ACCESSORY)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var clip by remember(paths, yaw, zoom, accessory.id, scene.id) { mutableStateOf<QuaterniusClip?>(null) }
    var played by remember(paths, yaw, zoom, accessory.id, scene.id) { mutableStateOf<String?>(null) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ -> resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(resumed) { if(!resumed) clip=null }
    val backgroundPath = QuaterniusMesh.scenePath(scene)
    var background by remember(backgroundPath) { mutableStateOf<IntArray?>(null) }
    var sceneReady by remember(backgroundPath) { mutableStateOf(backgroundPath == null) }
    var sceneError by remember(backgroundPath) { mutableStateOf(false) }
    LaunchedEffect(backgroundPath) {
        if (backgroundPath != null) {
            try {
                background = withContext(Dispatchers.IO) {
                    val bitmap = assets.open(backgroundPath).use { BitmapFactory.decodeStream(it) } ?: error("Invalid scene")
                    try {
                        require(bitmap.width == QuaterniusMesh.SIZE && bitmap.height == QuaterniusMesh.SIZE)
                        IntArray(QuaterniusMesh.SIZE * QuaterniusMesh.SIZE).also { bitmap.getPixels(it, 0, QuaterniusMesh.SIZE, 0, 0, bitmap.width, bitmap.height) }
                    } finally { bitmap.recycle() }
                }
                sceneReady = true
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { sceneError = true }
        }
    }
    var image by remember(parts, scene.id, sceneReady, accessory.id) { mutableStateOf<RenderedAvatarFrame?>(null) }
    var renderError by remember(parts, yaw, zoom, scene.id, sceneReady, accessory.id, clip) { mutableStateOf(false) }
    var motionError by remember(paths, yaw, zoom, accessory.id, scene.id) { mutableStateOf(false) }
    LaunchedEffect(parts, yaw, zoom, scene.id, sceneReady, accessory.id, clip, resumed) {
        if (!sceneReady || !resumed) return@LaunchedEffect
        val ready = parts ?: return@LaunchedEffect
        val selected = clip
        suspend fun renderFrame(posed: List<QuaterniusPart>): RenderedAvatarFrame = withContext(Dispatchers.Default) {
            val context = coroutineContext
            val size = if (selected == null) QuaterniusMesh.SIZE else QuaterniusMesh.ANIMATED_SIZE
            val pixels = QuaterniusMesh.render(QuaterniusAccessories.attach(posed,accessory), yaw, scene.color, background, size=size, zoom=zoom, checkCancelled = { context.ensureActive() })
            RenderedAvatarFrame(Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap(),yaw,zoom)
        }
        try {
            if(selected == null) image = renderFrame(ready)
            else {
                motionError=false
                val clips=withContext(Dispatchers.IO) {
                    paths.mapIndexed { i,path -> coroutineContext.ensureActive();QuaterniusMotion.read(assets.open(QuaterniusMotion.path(path,selected)),ready[i],selected) }
                }
                require(QuaterniusMotion.synchronized(clips))
                val first=clips.first();val start=SystemClock.elapsedRealtime();var last=-1
                // One bounded clip. Skip late frames instead of building a render queue.
                while(true) {
                    coroutineContext.ensureActive()
                    val elapsed=(SystemClock.elapsedRealtime()-start).coerceAtLeast(0)
                    val index=(elapsed*(first.frameCount-1)/first.durationMs).toInt().coerceIn(0,first.frameCount-1)
                    if(index!=last) {
                        val posed=withContext(Dispatchers.Default) { clips.mapIndexed { i,motion -> coroutineContext.ensureActive();motion.frame(ready[i],index) } }
                        image=renderFrame(posed);last=index
                    }
                    if(index==first.frameCount-1)break
                    val next=start+((index+1L)*first.durationMs+first.frameCount-2)/(first.frameCount-1)
                    delay((next-SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                }
                played=selected.suffix
                clip=null
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { if(selected==null)renderError=true else {motionError=true;clip=null} }
    }
    Box(Modifier.fillMaxWidth().height(240.dp).testTag("avatar_quaternius")
        .pointerInput(Unit) {
            var angle = 0f
            detectHorizontalDragGestures(onDragStart = { angle = currentYaw }) { change, amount ->
                change.consume()
                angle = AvatarMesh.angle(angle + amount * 180f / size.width.coerceAtLeast(1))
                updateYaw(angle)
            }
        }, contentAlignment=Alignment.Center) {
        val ready = image
        when {
            loadError || renderError || sceneError -> Text("Não foi possível carregar os modelos. Volte à prévia original.", color=Color.White, modifier=Modifier.testTag("avatar_quaternius_error"))
            ready != null -> Image(ready.bitmap, contentDescription="Quaternius 3D, rotação ${ready.yaw.toInt()} graus", modifier=Modifier.fillMaxSize().testTag("avatar_quaternius_image").semantics { stateDescription="Zoom ${(ready.zoom*100).toInt()}%" })
            else -> CircularProgressIndicator()
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp), verticalAlignment=Alignment.CenterVertically) {
        Text("Zoom ${(zoom*100).toInt()}%", color=Color.White, fontSize=12.sp, modifier=Modifier.testTag("quaternius_zoom_value"))
        Slider(value=zoom,onValueChange={zoom=it},valueRange=1f..1.35f,modifier=Modifier.weight(1f).padding(horizontal=8.dp).testTag("quaternius_zoom"))
        TextButton(onClick={zoom=1f},modifier=Modifier.testTag("quaternius_zoom_reset")){Text("100%")}
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center) {
        TextButton(onClick={played=null;clip=QuaterniusClip.IDLE},enabled=resumed && image?.yaw==yaw && image?.zoom==zoom && clip==null && !renderError,modifier=Modifier.testTag("quaternius_idle")){Text("Repouso")}
        TextButton(onClick={played=null;clip=QuaterniusClip.WAVE},enabled=resumed && image?.yaw==yaw && image?.zoom==zoom && clip==null && !renderError,modifier=Modifier.testTag("quaternius_wave")){Text("Acenar")}
        if(clip!=null)TextButton(onClick={clip=null},modifier=Modifier.testTag("quaternius_stop")){Text("Parar")}
    }
    if(clip!=null) Text("Reproduzindo prévia…",modifier=Modifier.testTag("quaternius_playing"),color=Color.White,fontSize=12.sp)
    if(played!=null) Text("Prévia concluída",modifier=Modifier.testTag("quaternius_motion_done"),color=Color(0xFFBAC8DB),fontSize=11.sp)
    if(motionError) Text("Animação indisponível. A prévia estática continua disponível.",modifier=Modifier.testTag("quaternius_motion_error"),color=Color.White,fontSize=12.sp)
    Text("Modelos Quaternius • arraste para girar • animações curtas sob demanda • acessórios adaptados. Floresta e deserto usam cenários pré-renderizados.",color=Color(0xFFBAC8DB),fontSize=11.sp,modifier=Modifier.padding(horizontal=12.dp))
}
