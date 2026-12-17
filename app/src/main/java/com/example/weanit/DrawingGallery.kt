package com.example.weanit

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Drawings kept inside Wean It, as PNG files in the app's own storage. */
internal class DrawingGallery(context: Context) {
    private val folder = File(context.applicationContext.filesDir, "drawings").apply { mkdirs() }

    fun drawings(): List<File> =
        folder.listFiles { file -> file.extension == "png" }.orEmpty().sortedByDescending { it.lastModified() }

    /** Saves over [existing] when given (keep editing a saved drawing), otherwise as a new drawing. */
    fun save(bitmap: Bitmap, existing: File?): File {
        val file = existing?.takeIf { it.parentFile == folder } ?: File(folder, "drawing-${System.currentTimeMillis()}.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file
    }

    fun load(file: File): Bitmap? = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()

    /** A small copy for the gallery grid, so a big gallery doesn't fill the phone's memory. */
    fun thumbnail(file: File, longestSide: Int = 360): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= longestSide) sample *= 2
        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    fun delete(file: File): Boolean = file.parentFile == folder && file.delete()
}

/** Copies a picture into the phone's own gallery, in a "Wean It" album. */
internal suspend fun saveToPhoneGallery(context: Context, bitmap: Bitmap): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val name = "WeanIt-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Wean It")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching false
        val written = resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: false
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        }
        if (!written) resolver.delete(uri, null, null)
        written
    }.getOrDefault(false)
}

/** Android 9 and older need storage permission to add to the phone's gallery. */
internal fun needsGalleryPermission(context: Context): Boolean = Build.VERSION.SDK_INT < 29 &&
    ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED

@Composable
internal fun DrawingGalleryScreen(open: (File) -> Unit, newDrawing: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val gallery = remember(context) { DrawingGallery(context) }
    var refresh by remember { mutableIntStateOf(0) }
    val files = remember(refresh) { gallery.drawings() }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    val current = files.firstOrNull { it.path == viewing }
    BackHandler { if (current != null) viewing = null else back() }
    if (current != null) {
        DrawingViewer(current, gallery, { open(current) }, { viewing = null; refresh++ }) { viewing = null }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header("Your drawings", if (files.isEmpty()) "Drawings you save appear here." else "${files.size} saved")
        Primary("New drawing", newDrawing)
        Secondary("Back to Craving", back)
        LazyVerticalGrid(GridCells.Adaptive(140.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(files, key = { it.path }) { file ->
                val thumb by produceState<ImageBitmap?>(null, file) {
                    value = withContext(Dispatchers.IO) { gallery.thumbnail(file)?.asImageBitmap() }
                }
                Card(Modifier.fillMaxWidth().aspectRatio(0.75f).clickable(onClickLabel = "Open drawing") { viewing = file.path }) {
                    thumb?.let {
                        Image(bitmap = it, contentDescription = "Saved drawing", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawingViewer(file: File, gallery: DrawingGallery, keepDrawing: () -> Unit, deleted: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val image by produceState<Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { gallery.load(file) } }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var notice by rememberSaveable { mutableStateOf("") }
    fun copyToPhone() {
        val bitmap = image ?: return
        scope.launch {
            notice = if (saveToPhoneGallery(context, bitmap)) "Saved to your phone's gallery" else "Couldn't save to your phone's gallery"
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) copyToPhone() else notice = "Wean It needs storage permission to save to your gallery"
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Drawing", SimpleDateFormat("d MMM yyyy, HH:mm", Locale.UK).format(Date(file.lastModified())))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            image?.let {
                Image(bitmap = it.asImageBitmap(), contentDescription = "Your drawing", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            }
        }
        if (notice.isNotEmpty()) Body(notice)
        Primary("Keep drawing", keepDrawing)
        Secondary("Save to phone gallery") {
            if (needsGalleryPermission(context)) permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else copyToPhone()
        }
        Secondary("Delete") { confirmDelete = true }
        Secondary("Back to drawings", back)
    }
    if (confirmDelete) DialogContent("Delete this drawing?", { confirmDelete = false }) {
        Body("It's removed from your Wean It gallery. Copies saved to your phone's gallery stay there.")
        DialogSave("Delete") {
            gallery.delete(file)
            confirmDelete = false
            deleted()
        }
    }
}
