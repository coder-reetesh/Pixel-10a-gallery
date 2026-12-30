package com.example.pixelgallery

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

private data class MediaItem(val uri: Uri, val name: String, val mime: String, val date: Long, val path: String) {
    val video get() = mime.startsWith("video/")
}
private data class TrashItem(val id: String, val name: String, val mime: String, val path: String, val originalPath: String, val date: Long)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { GalleryScreen() } }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable private fun GalleryScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("pixel_gallery", Context.MODE_PRIVATE) }
    var lockEnabled by remember { mutableStateOf(prefs.getBoolean("lock", false)) }
    var unlocked by remember { mutableStateOf(!lockEnabled) }
    var tab by remember { mutableStateOf("Photos") }
    var media by remember { mutableStateOf(emptyList<MediaItem>()) }
    var trash by remember { mutableStateOf(loadTrash(context)) }
    var selectedUris by remember { mutableStateOf(setOf<String>()) }
    var actionItem by remember { mutableStateOf<MediaItem?>(null) }
    var preview by remember { mutableStateOf<MediaItem?>(null) }
    var dialog by remember { mutableStateOf("") }
    var input by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("Pictures/Pixel Gallery") }
    var darkOverride by remember { mutableStateOf(prefs.getString("theme", "system") ?: "system") }
    var pending by remember { mutableStateOf("copy") }
    var refresh by remember { mutableIntStateOf(0) }
    fun toast(s: String) = Toast.makeText(context, s, Toast.LENGTH_LONG).show()
    fun reload() { media = queryMedia(context, tab == "Videos"); trash = loadTrash(context); refresh++ }
    fun authenticate(onSuccess: () -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(context).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) { toast("Set a device screen lock or enroll a fingerprint in Android Settings first."); return }
        val prompt = BiometricPrompt(context as FragmentActivity, ContextCompat.getMainExecutor(context), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { unlocked = true; onSuccess() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { toast(errString.toString()) }
        })
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Pixel Gallery").setSubtitle("Use your fingerprint or device screen lock").setAllowedAuthenticators(authenticators).build())
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) reload() else toast("Photo/video access is needed to show your library.") }
    fun requestAccess() { val p = if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE); permissionLauncher.launch(p) }
    LaunchedEffect(Unit) { if (lockEnabled) authenticate { requestAccess(); reload() } else requestAccess() }
    LaunchedEffect(tab, refresh) { if (unlocked && tab != "Bin") media = queryMedia(context, tab == "Videos") }
    val isDark = when (darkOverride) { "dark" -> true; "light" -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (isDark) darkColorScheme() else lightColorScheme()) {
        if (lockEnabled && !unlocked) {
            Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Icon(Icons.Default.Lock, null, Modifier.size(56.dp)); Text("Pixel Gallery is locked", style = MaterialTheme.typography.headlineSmall); Button(onClick = { authenticate { requestAccess(); reload() } }) { Text("Unlock") } } }
        } else Scaffold(topBar = {
            TopAppBar(title = { Column { Text("Pixel Gallery", fontWeight = FontWeight.SemiBold); Text("Offline · Free · Ad-free", style = MaterialTheme.typography.labelSmall) } }, actions = {
                if (tab != "Bin" && tab != "Albums") IconButton(onClick = { selectedUris = if (selectedUris.size == media.size) emptySet() else media.map { it.uri.toString() }.toSet() }) { Icon(Icons.Default.SelectAll, "Select all") }
                IconButton(onClick = { dialog = "settings" }) { Icon(Icons.Default.Settings, "Settings") }
                IconButton(onClick = { dialog = "album"; input = "" }) { Icon(Icons.Default.CreateNewFolder, "Create album") }
            })
        }, bottomBar = { NavigationBar { listOf("Photos" to Icons.Default.PhotoLibrary, "Videos" to Icons.Default.Videocam, "Albums" to Icons.Default.Folder, "Bin" to Icons.Default.Delete).forEach { (label, icon) -> NavigationBarItem(selected = tab == label, onClick = { tab = label; selectedUris = emptySet(); reload() }, icon = { Icon(icon, null) }, label = { Text(label) }) } } }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (selectedUris.isNotEmpty() && tab != "Bin") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        Text("${selectedUris.size} selected", style = MaterialTheme.typography.labelLarge)
                        TextButton(onClick = { pending = "copy"; dialog = "destination" }) { Text("Copy") }
                        TextButton(onClick = { pending = "move"; dialog = "destination" }) { Text("Move") }
                        TextButton(onClick = { dialog = "rename"; if (selectedUris.size == 1) input = media.firstOrNull { it.uri.toString() in selectedUris }?.name.orEmpty() }) { Text("Rename") }
                        TextButton(onClick = { dialog = "delete" }) { Text("Delete") }
                    }
                }
                when (tab) {
                    "Albums" -> {
                        val albums = (media.map { it.path }.filter { it.isNotBlank() } + listAlbums(context)).distinct().sorted()
                        if (albums.isEmpty()) Empty("No albums yet", "Create an album to organize your media.") else Column { albums.forEach { p -> ListItem(leadingContent = { Icon(Icons.Default.Folder, null) }, headlineContent = { Text(p.trimEnd('/').substringAfterLast('/').ifBlank { "Media" }) }, supportingContent = { Text(p) }) } }
                    }
                    "Bin" -> {
                        if (trash.isEmpty()) Empty("Recycle Bin is empty", "Deleted items you send here can be restored or permanently cleared.") else {
                            LazyVerticalGrid(columns = GridCells.Adaptive(112.dp), contentPadding = PaddingValues(4.dp)) {
                                items(trash, key = { it.id }) { t ->
                                    Column(Modifier.padding(4.dp)) { AsyncImage(model = File(context.filesDir, "trash/${t.id}"), contentDescription = t.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f)); Text(t.name, maxLines = 1, style = MaterialTheme.typography.labelSmall); Row { TextButton(onClick = { restoreTrash(context, t, { toast("Restored ${t.name}"); reload() }, { toast("Restore failed: $it") }) }) { Text("Restore") }; TextButton(onClick = { dialog = "permanent"; input = t.id }) { Text("Clear") } } }
                                }
                            }
                        }
                    }
                    else -> if (media.isEmpty()) Empty("No media found", "Allow photo/video access or add media to your device.", { requestAccess() }) else LazyVerticalGrid(columns = GridCells.Adaptive(112.dp), contentPadding = PaddingValues(3.dp)) {
                        items(media, key = { it.uri.toString() }) { item ->
                            val chosen = item.uri.toString() in selectedUris
                            Box(Modifier.padding(2.dp)) {
                                AsyncImage(model = item.uri, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(1f).combinedClickable(onClick = { if (selectedUris.isNotEmpty()) selectedUris = if (chosen) selectedUris - item.uri.toString() else selectedUris + item.uri.toString() else preview = item }, onLongClick = { selectedUris = selectedUris + item.uri.toString() }))
                                if (item.video) Icon(Icons.Default.PlayCircle, null, Modifier.align(Alignment.BottomEnd).padding(5.dp), tint = androidx.compose.ui.graphics.Color.White)
                                if (chosen) Icon(Icons.Default.CheckCircle, null, Modifier.align(Alignment.TopStart).padding(5.dp), tint = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = { actionItem = item; dialog = "actions" }, modifier = Modifier.align(Alignment.TopEnd)) { Icon(Icons.Default.MoreVert, "Actions", tint = androidx.compose.ui.graphics.Color.White) }
                            }
                        }
                    }
                }
            }
        }
        preview?.let { m -> AlertDialog(onDismissRequest = { preview = null }, title = { Text(m.name) }, text = { AsyncImage(model = m.uri, contentDescription = m.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp)) }, confirmButton = { TextButton(onClick = { actionItem = m; preview = null; dialog = "actions" }) { Text("Actions") } }, dismissButton = { TextButton(onClick = { preview = null }) { Text("Close") } }) }
        when (dialog) {
            "actions" -> actionItem?.let { m -> AlertDialog(onDismissRequest = { dialog = ""; actionItem = null }, title = { Text(m.name) }, text = { Text("Choose an action for this item.") }, confirmButton = { TextButton(onClick = { input = m.name; dialog = "rename" }) { Text("Rename") }, dismissButton = { Row { TextButton(onClick = { selectedUris = setOf(m.uri.toString()); pending = "copy"; dialog = "destination" }) { Text("Copy") }; TextButton(onClick = { selectedUris = setOf(m.uri.toString()); pending = "move"; dialog = "destination" }) { Text("Move") }; TextButton(onClick = { selectedUris = setOf(m.uri.toString()); dialog = "delete" }) { Text("Delete") } } }) }
            "delete" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Delete items?") }, text = { Text("Are you sure you want to delete these items?") }, confirmButton = { TextButton(onClick = { val chosen = media.filter { it.uri.toString() in selectedUris }; var ok = 0; chosen.forEach { item -> if (moveToTrash(context, item, { ok++ }, { toast("Could not trash ${item.name}: $it") })) {} }; selectedUris = emptySet(); dialog = ""; actionItem = null; reload(); toast("Moved ${ok} item(s) to Recycle Bin") }) { Text("Yes") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("No") } })
            "rename" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Rename item") }, text = { OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("File name") }, singleLine = true) }, confirmButton = { TextButton(onClick = { val m = media.firstOrNull { it.uri.toString() in selectedUris } ?: actionItem; if (m != null && input.isNotBlank()) try { val n = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, input.trim()) }; context.contentResolver.update(m.uri, n, null, null); toast("Rename requested") } catch (e: Exception) { toast("Rename failed: ${e.message}") }; selectedUris = emptySet(); dialog = ""; actionItem = null; reload() }) { Text("Save") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } })
            "destination" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text(if (pending == "copy") "Copy to album/folder" else "Move to album/folder") }, text = { Column { Text("Enter a shared-storage folder path, for example Pictures/Pixel Gallery/Trips."); OutlinedTextField(value = destination, onValueChange = { destination = it }, label = { Text("Folder path") }) } }, confirmButton = { TextButton(onClick = { val chosen = media.filter { it.uri.toString() in selectedUris }; var count = 0; chosen.forEach { runCatching { copyMove(context, it, destination, pending == "move"); count++ }.onFailure { toast("Operation failed: ${it.message}") } }; toast("Completed for $count item(s)"); selectedUris = emptySet(); dialog = ""; reload() }) { Text("Continue") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } })
            "album" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Create album") }, text = { OutlinedTextField(value = input, onValueChange = { input = it }, label = { Text("Album name") }, singleLine = true) }, confirmButton = { TextButton(onClick = { val clean = input.trim().replace("/", "-").replace("..", "-"); if (clean.isNotBlank()) { val path = "Pictures/Pixel Gallery/$clean/"; createAlbum(context, path, { toast("Album created: $clean") }, { toast("Could not create album: $it") }) }; dialog = ""; reload() }) { Text("Create") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } })
            "permanent" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Permanently delete?") }, text = { Text("This cannot be undone.") }, confirmButton = { TextButton(onClick = { trash.firstOrNull { it.id == input }?.let { File(context.filesDir, "trash/${it.id}").delete() }; saveTrash(context, trash.filterNot { it.id == input }); dialog = ""; reload() }) { Text("Delete forever") } }, dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } })
            "settings" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Settings") }, text = { Column {
                Text("Appearance", style = MaterialTheme.typography.titleSmall)
                listOf("system" to "Follow system", "light" to "Light", "dark" to "Dark").forEach { (value, label) -> Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = darkOverride == value, onClick = { darkOverride = value; prefs.edit().putString("theme", value).apply() }); Text(label) } }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text("App lock"); Text("Optional fingerprint or device PIN/pattern", style = MaterialTheme.typography.bodySmall) }; Switch(checked = lockEnabled, onCheckedChange = { enabled -> if (enabled) authenticate { lockEnabled = true; unlocked = true; prefs.edit().putBoolean("lock", true).apply() } else { lockEnabled = false; unlocked = true; prefs.edit().putBoolean("lock", false).apply() } }) }
                Text("Offline app: no ad, analytics, or network SDKs.", style = MaterialTheme.typography.bodySmall)
            } }, confirmButton = { TextButton(onClick = { dialog = "" }) { Text("Done") } })
        }
    }
}

@Composable private fun Empty(title: String, message: String, action: (() -> Unit)? = null) { Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) { Icon(Icons.Default.PhotoLibrary, null, Modifier.size(54.dp), tint = MaterialTheme.colorScheme.primary); Spacer(Modifier.height(12.dp)); Text(title, style = MaterialTheme.typography.titleLarge); Text(message, style = MaterialTheme.typography.bodyMedium); action?.let { Button(onClick = it) { Text("Grant access") } } } }

private fun queryMedia(context: Context, videos: Boolean): List<MediaItem> {
    val resolver = context.contentResolver; val base = if (videos) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DATE_ADDED, MediaStore.MediaColumns.RELATIVE_PATH)
    val out = mutableListOf<MediaItem>()
    runCatching { resolver.query(base, cols, null, null, "${MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c -> while (c.moveToNext()) { val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)); out += MediaItem(ContentUris.withAppendedId(base, id), c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)) ?: "Untitled", c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)) ?: "application/octet-stream", c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)), c.getString(c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH)) ?: "") } } }
    return out
}
private fun listAlbums(context: Context): List<String> = (File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "Pixel Gallery").listFiles()?.filter { it.isDirectory }?.map { "Pictures/Pixel Gallery/${it.name}/" } ?: emptyList())
private fun createAlbum(context: Context, path: String, success: () -> Unit, error: (String) -> Unit) { try { val name = ".pixelgallery_album_${UUID.randomUUID()}.nomedia"; val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream"); put(MediaStore.MediaColumns.RELATIVE_PATH, path) }; val u = context.contentResolver.insert(MediaStore.Files.getContentUri("external"), v) ?: throw Exception("Storage provider rejected folder"); context.contentResolver.delete(u, null, null); val f = File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "Pixel Gallery/${path.trimEnd('/').substringAfterLast('/')}"); f.mkdirs(); success() } catch (e: Exception) { error(e.message ?: "Storage permission needed") } }
private fun copyMove(context: Context, item: MediaItem, destination: String, move: Boolean) { val r = context.contentResolver; val collection = if (item.video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI; val path = destination.trim('/') + "/"; val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, item.name); put(MediaStore.MediaColumns.MIME_TYPE, item.mime); put(MediaStore.MediaColumns.RELATIVE_PATH, path) }; val target = r.insert(collection, v) ?: throw Exception("Could not create destination item"); try { val input = r.openInputStream(item.uri) ?: throw Exception("Cannot read source"); val output = r.openOutputStream(target) ?: throw Exception("Cannot write destination"); input.use { i -> output.use { o -> i.copyTo(o) } }; if (move) { val deleted = r.delete(item.uri, null, null); if (deleted <= 0) throw Exception("Copied, but Android did not allow removing the original") } } catch (e: Exception) { if (!move) r.delete(target, null, null); throw e } }
private fun moveToTrash(context: Context, item: MediaItem, success: () -> Unit, error: (String) -> Unit): Boolean { return try { val folder = File(context.filesDir, "trash").apply { mkdirs() }; val id = UUID.randomUUID().toString() + if (item.name.contains('.')) "." + item.name.substringAfterLast('.') else ".bin"; val target = File(folder, id); context.contentResolver.openInputStream(item.uri).use { input -> if (input == null) throw Exception("Cannot read file"); target.outputStream().use { output -> input.copyTo(output) } }; val record = TrashItem(id, item.name, item.mime, item.path, item.path, System.currentTimeMillis()); val all = loadTrash(context) + record; saveTrash(context, all); try { val count = context.contentResolver.delete(item.uri, null, null); if (count <= 0) throw Exception("Android did not allow removing the original. It may still appear in the gallery.") } catch (e: Exception) { saveTrash(context, all.filterNot { it.id == id }); target.delete(); throw e }; success(); true } catch (e: Exception) { error(e.message ?: "Could not move item to Recycle Bin"); false } }
private fun loadTrash(context: Context): List<TrashItem> { val arr = runCatching { JSONArray(context.getSharedPreferences("pixel_gallery", Context.MODE_PRIVATE).getString("trash", "[]")) }.getOrElse { JSONArray() }; return (0 until arr.length()).mapNotNull { i -> runCatching { val o = arr.getJSONObject(i); TrashItem(o.getString("id"), o.getString("name"), o.getString("mime"), o.optString("path"), o.optString("originalPath"), o.optLong("date")) }.getOrNull() }.filter { File(context.filesDir, "trash/${it.id}").exists() } }
private fun saveTrash(context: Context, items: List<TrashItem>) { val a = JSONArray(); items.forEach { t -> a.put(JSONObject().put("id", t.id).put("name", t.name).put("mime", t.mime).put("path", t.path).put("originalPath", t.originalPath).put("date", t.date)) }; context.getSharedPreferences("pixel_gallery", Context.MODE_PRIVATE).edit().putString("trash", a.toString()).apply() }
private fun restoreTrash(context: Context, t: TrashItem, success: () -> Unit, error: (String) -> Unit) { try { val video = t.mime.startsWith("video/"); val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI; val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, t.name); put(MediaStore.MediaColumns.MIME_TYPE, t.mime); put(MediaStore.MediaColumns.RELATIVE_PATH, t.originalPath.ifBlank { if (video) "Movies/Restored/" else "Pictures/Restored/" }) }; val uri = context.contentResolver.insert(collection, v) ?: throw Exception("Could not create restored media"); context.contentResolver.openOutputStream(uri).use { out -> if (out == null) throw Exception("Cannot write restored media"); File(context.filesDir, "trash/${t.id}").inputStream().use { it.copyTo(out) } }; File(context.filesDir, "trash/${t.id}").delete(); saveTrash(context, loadTrash(context).filterNot { it.id == t.id }); success() } catch (e: Exception) { error(e.message ?: "Restore failed") } }
