package com.diegoluan.stackfactory.avatar

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Baked catalog images. No live mesh processing and no process-wide bitmap cache. */
@Composable
internal fun QuaterniusThumbnail(body: AvatarItem, item: AvatarItem) {
    val assets = LocalContext.current.applicationContext.assets
    val path = remember(body.id,item.id) { QuaterniusMesh.thumbnailPath(body,item) }
    var image by remember(path) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(path) {
        try {
            image = withContext(Dispatchers.IO) {
                val bitmap=assets.open(path).use { BitmapFactory.decodeStream(it) } ?: error("Invalid thumbnail")
                if(bitmap.width != 128 || bitmap.height != 128) {
                    bitmap.recycle()
                    error("Invalid thumbnail dimensions")
                }
                bitmap.asImageBitmap()
            }
        } catch(e: CancellationException) { throw e }
        catch(e: Exception) { image=null }
    }
    Box(Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).background(Color(item.color))
        .border(1.dp,Color.White.copy(alpha=.3f),RoundedCornerShape(8.dp))) {
        image?.let { Image(it,contentDescription=null,modifier=Modifier.fillMaxSize().testTag("avatar_thumbnail_${body.id}_${item.id}")) }
    }
}
