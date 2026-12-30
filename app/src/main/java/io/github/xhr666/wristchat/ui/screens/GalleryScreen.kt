package io.github.xhr666.wristchat.ui.screens

import android.content.ContentUris
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xhr666.wristchat.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 相册条目:来自系统媒体库(uri)或 App 目录(file) */
data class GalleryItem(val uri: Uri?, val file: File?, val date: Long, val name: String)

/** 相册权限展示规则：未授权时必须给出授权入口，不能静默显示空目录。 */
object GalleryPerm {
    fun shouldShowPrompt(granted: Boolean, itemCount: Int): Boolean = !granted && itemCount == 0
    fun shouldShowBanner(granted: Boolean, itemCount: Int): Boolean = !granted && itemCount > 0
}

/**
 * 内置相册(不调用系统选择器):
 * - 数据源:① 系统媒体库图片(截图/照片) ② App 目录 filesDir/images
 * - 打开即刷新,并且每 2 秒自动刷新一次(实时);
 * - 3 列网格,点一下即选中
 */
@Composable
fun GalleryScreen(onPickMany: (List<GalleryItem>) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalWrist.current
    var items by remember { mutableStateOf<List<GalleryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var nonce by remember { mutableStateOf(0) }
    var sizeInfo by remember { mutableStateOf("") }
    val selected = remember { mutableStateListOf<GalleryItem>() }
    // 读系统媒体库需要权限:Android 13+ 是 READ_MEDIA_IMAGES,12 及以下是 READ_EXTERNAL_STORAGE
    val permName = remember {
        if (android.os.Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_IMAGES"
        else android.Manifest.permission.READ_EXTERNAL_STORAGE
    }
    var granted by remember {
        mutableStateOf(ctx.checkSelfPermission(permName) == android.content.pm.PackageManager.PERMISSION_GRANTED)
    }
    val permLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { ok ->
        granted = ok
        nonce++
    }

    suspend fun scan(): List<GalleryItem> = withContext(Dispatchers.IO) {
        val out = mutableListOf<GalleryItem>()
        // ① App 目录
        val dir = File(ctx.filesDir, "images").apply { mkdirs() }
        dir.listFiles()?.filter { it.isFile && it.name.matches(Regex("(?i).*\\.(jpg|jpeg|png|webp|gif)$")) }
            ?.forEach { out.add(GalleryItem(null, it, it.lastModified(), it.name)) }
        // ② 系统媒体库(无权限时只能看到 App 自己的目录)
        if (granted) runCatching {
            val proj = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED)
            ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cur ->
                val idCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                var n = 0
                while (cur.moveToNext() && n < 300) {
                    val id = cur.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    out.add(GalleryItem(uri, null, cur.getLong(dateCol) * 1000L, cur.getString(nameCol) ?: ""))
                    n++
                }
            }
        }
        out.sortedByDescending { it.date }
    }

    // 仅在打开、手动刷新或媒体库实际变化时扫描（取消每 2 秒空转轮询省电）
    LaunchedEffect(nonce, granted) {
        val fresh = scan()
        items = fresh
        loading = false
        sizeInfo = "${fresh.size} 张"
    }
    DisposableEffect(granted) {
        if (!granted) return@DisposableEffect onDispose {}
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val bump = Runnable { nonce++ }
        val observer = object : android.database.ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                handler.removeCallbacks(bump)
                handler.postDelayed(bump, 400L)
            }
        }
        runCatching {
            ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
        onDispose {
            handler.removeCallbacks(bump)
            runCatching { ctx.contentResolver.unregisterContentObserver(observer) }
        }
    }

    SwipeBackContainer(onBack = onBack) {
        ScreenScaffold(
            title = "相册" + if (sizeInfo.isNotEmpty()) " · $sizeInfo" else "",
            actions = {
                SmallIconAction(Icons.Filled.Refresh, "刷新相册") { nonce++ }
                SmallIconAction(Icons.Filled.KeyboardArrowLeft, "返回") { onBack() }
            },
            onHeaderSwipeBack = onBack,
        ) {
            Column(Modifier.fillMaxSize()) {
            if (loading) {
                Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                    Text("扫描中…", color = c.hint, fontSize = 12.sp)
                }
            } else if (GalleryPerm.shouldShowPrompt(granted, items.size)) {
                Column(
                    Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text("需要「读取照片」权限才能显示手表里的截图/照片", color = c.hint, fontSize = 11.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    SmallPillAction("去授权", accent = true) { permLauncher.launch(permName) }
                }
            } else if (items.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
                    Text("没有找到图片\n(手表截图/照片或应用目录里的图片)", color = c.hint, fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            } else {
                if (GalleryPerm.shouldShowBanner(granted, items.size)) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
                        Text("点此授权读取手表相册", color = c.accent, fontSize = 11.sp,
                            modifier = Modifier.clickable { permLauncher.launch(permName) }.padding(4.dp))
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    // weight(1f):把剩余高度给网格,底部"完成"按钮才有位置
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(
                        start = 18.dp, end = 18.dp,
                        top = 14.dp, bottom = LocalListBottomPad.current,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(items) { it ->
                        val idx = selected.indexOf(it)
                        GalleryCell(it, c, selected = idx >= 0, order = idx + 1) {
                            if (idx >= 0) selected.remove(it) else selected.add(it)
                        }
                    }
                }
                // 多选:底部"完成(N)"按圆屏下弧安全居中
                if (selected.isNotEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(bottom = 14.dp, top = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        SmallPillAction("完成(${selected.size})", accent = true) { onPickMany(selected.toList()) }
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun GalleryCell(item: GalleryItem, c: WristColors, selected: Boolean, order: Int, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null, item.uri, item.file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (item.uri != null) {
                    if (android.os.Build.VERSION.SDK_INT >= 29)
                        ctx.contentResolver.loadThumbnail(item.uri, android.util.Size(160, 160), null)
                    else null
                } else if (item.file != null) {
                    val o = android.graphics.BitmapFactory.Options().apply { inSampleSize = 4 }
                    android.graphics.BitmapFactory.decodeFile(item.file.absolutePath, o)
                } else null
            }.getOrNull()
        }
    }
    Box(
        Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surface)
            .border(if (selected) 2.dp else 0.8.dp, if (selected) c.accent else c.border, RoundedCornerShape(10.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        val b = bmp
        if (b != null) {
            Image(bitmap = b.asImageBitmap(), contentDescription = item.name,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Text("…", color = c.hint, fontSize = 12.sp)
        }
        if (selected) {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x52000000)))
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(c.accent),
                contentAlignment = Alignment.Center,
            ) {
                Text("$order", color = androidx.compose.ui.graphics.Color.White, fontSize = 11.sp,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            }
        }
    }
}
