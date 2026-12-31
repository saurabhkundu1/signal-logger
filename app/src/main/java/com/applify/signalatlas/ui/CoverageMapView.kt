package com.applify.signalatlas.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.applify.signalatlas.R
import com.applify.signalatlas.data.SignalReading
import com.applify.signalatlas.data.SignalStrengthTier
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun CoverageMapCardContent(
    readings: List<SignalReading>,
    hasLocationPermission: Boolean,
) {
    var fullScreen by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .clip(RoundedCornerShape(16.dp))
        ) {
            InteractiveOsmMap(
                readings = readings,
                hasLocationPermission = hasLocationPermission,
                isFullScreen = false,
                onExpandClick = { fullScreen = true },
                modifier = Modifier.fillMaxSize()
            )
        }

        SignalColorLegend()
    }

    if (fullScreen) {
        Dialog(
            onDismissRequest = { fullScreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "Coverage Map",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 4.dp)
                        )
                        TextButton(onClick = { fullScreen = false }) {
                            Text("Close", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        InteractiveOsmMap(
                            readings = readings,
                            hasLocationPermission = hasLocationPermission,
                            isFullScreen = true,
                            onExpandClick = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            SignalColorLegend()
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SignalColorLegend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SignalStrengthTier.entries.forEach { tier ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Color(tier.colorHex))
                )
                Text(
                    text = tier.label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@SuppressLint("ClickableViewAccessibility")
@Composable
private fun InteractiveOsmMap(
    readings: List<SignalReading>,
    hasLocationPermission: Boolean,
    isFullScreen: Boolean,
    onExpandClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    var selectedReading by remember { mutableStateOf<SignalReading?>(null) }
    var mapRef by remember { mutableStateOf<MapView?>(null) }
    var locationOverlayRef by remember { mutableStateOf<MyLocationNewOverlay?>(null) }
    var hasCenteredInitially by remember { mutableStateOf(false) }

    val markerDrawables = remember(context) {
        SignalStrengthTier.entries.associateWith { tier ->
            createColoredMarkerDrawable(context, tier.colorHex.toInt())
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val config = Configuration.getInstance()
                config.userAgentValue = "${ctx.packageName}/1.4.2 (Android)"
                val osmBase = File(ctx.cacheDir, "osmdroid")
                config.osmdroidBasePath = osmBase
                config.osmdroidTileCache = File(osmBase, "tiles")

                MapView(ctx).apply {
                    setTileSource(TileSourceFactory.MAPNIK)
                    setMultiTouchControls(true)
                    controller.setZoom(14.0)

                    setOnTouchListener { v, event ->
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                                v.parent?.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                v.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                        false
                    }

                    if (hasLocationPermission) {
                        val myLoc = MyLocationNewOverlay(GpsMyLocationProvider(ctx), this).apply {
                            enableMyLocation()
                        }
                        overlays.add(myLoc)
                        locationOverlayRef = myLoc
                    }

                    val initialCenter = readings.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
                        ?: GeoPoint(20.5937, 78.9629)
                    controller.setCenter(initialCenter)
                    if (readings.isEmpty()) controller.setZoom(4.5)
                    mapRef = this
                }
            },
            update = { mapView ->
                val prev = mapView.tag as? MapRenderState
                val readingsCount = readings.size
                val lastTimestamp = readings.lastOrNull()?.timestamp
                val readingsHash = readings.hashCode()

                var myLoc = locationOverlayRef
                if (hasLocationPermission && myLoc == null) {
                    myLoc = MyLocationNewOverlay(GpsMyLocationProvider(mapView.context), mapView).apply {
                        enableMyLocation()
                    }
                    locationOverlayRef = myLoc
                } else if (!hasLocationPermission && myLoc != null) {
                    myLoc.disableMyLocation()
                    mapView.overlays.remove(myLoc)
                    locationOverlayRef = null
                    myLoc = null
                }

                val readingsChanged = prev == null ||
                    prev.readingsCount != readingsCount ||
                    prev.lastTimestamp != lastTimestamp ||
                    prev.readingsHash != readingsHash
                val permissionChanged = prev == null || prev.hasLocationPermission != hasLocationPermission

                val recent = readings.take(300)
                if (readingsChanged) {
                    mapView.overlays.removeAll { it !== myLoc }

                    recent.forEach { reading ->
                        val tier = SignalStrengthTier.fromDbm(reading.signalStrengthDbm)
                        val baseColor = tier.colorHex.toInt()
                        val point = GeoPoint(reading.latitude, reading.longitude)

                        val circle = Polygon(mapView).apply {
                            points = Polygon.pointsAsCircle(point, 65.0)
                            fillPaint.color = (baseColor and 0x00FFFFFF) or 0x44000000
                            outlinePaint.color = (baseColor and 0x00FFFFFF) or 0xAA000000.toInt()
                            outlinePaint.strokeWidth = 2f
                        }
                        mapView.overlays.add(circle)

                        val marker = Marker(mapView).apply {
                            position = point
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            icon = markerDrawables[tier]
                            setOnMarkerClickListener { _, _ ->
                                selectedReading = reading
                                true
                            }
                        }
                        mapView.overlays.add(marker)
                    }

                    if (myLoc != null && !mapView.overlays.contains(myLoc)) {
                        mapView.overlays.add(myLoc)
                    }
                } else if (permissionChanged && myLoc != null && !mapView.overlays.contains(myLoc)) {
                    mapView.overlays.add(myLoc)
                }

                if (readingsChanged || permissionChanged) {
                    mapView.tag = MapRenderState(
                        readingsCount = readingsCount,
                        lastTimestamp = lastTimestamp,
                        readingsHash = readingsHash,
                        hasLocationPermission = hasLocationPermission
                    )
                }

                if (!hasCenteredInitially) {
                    val target = myLoc?.myLocation ?: recent.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
                    if (target != null) {
                        mapView.controller.setCenter(target)
                        mapView.controller.setZoom(14.5)
                        hasCenteredInitially = true
                    }
                }
                mapView.invalidate()
            }
        )

        DisposableEffect(Unit) {
            onDispose {
                locationOverlayRef?.disableMyLocation()
                mapRef?.onDetach()
            }
        }

        // Top-right map controls: Recenter & Expand
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalIconButton(
                onClick = {
                    val map = mapRef ?: return@FilledTonalIconButton
                    val target = locationOverlayRef?.myLocation
                        ?: readings.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
                    if (target != null) {
                        map.controller.animateTo(target)
                        if (map.zoomLevelDouble < 14.0) map.controller.setZoom(15.0)
                    }
                },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.size(38.dp)
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_my_location_rounded),
                    contentDescription = "Recenter map",
                    modifier = Modifier.size(20.dp)
                )
            }

            if (!isFullScreen && onExpandClick != null) {
                FilledTonalIconButton(
                    onClick = onExpandClick,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier.size(38.dp)
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_fullscreen_rounded),
                        contentDescription = "Expand map",
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

        // Tooltip overlay for tapped marker
        selectedReading?.let { r ->
            val tier = SignalStrengthTier.fromDbm(r.signalStrengthDbm)
            val timeStr = remember(r.timestamp, locale) {
                SimpleDateFormat("d MMM · HH:mm", locale).format(Date(r.timestamp))
            }
            Card(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(10.dp),
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f)
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Color(tier.colorHex))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "${r.operatorName} · ${r.networkType}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                "${r.signalStrengthDbm} dBm (${tier.label}) · $timeStr",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    TextButton(onClick = { selectedReading = null }) {
                        Text("Close", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun createColoredMarkerDrawable(context: Context, colorInt: Int): BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val sizePx = (18 * density).toInt().coerceAtLeast(16)
    val bitmap = createBitmap(sizePx, sizePx)
    val canvas = Canvas(bitmap)
    val cx = sizePx / 2f
    val cy = sizePx / 2f
    val radius = sizePx / 2f - 2f

    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, radius, borderPaint)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = colorInt
        style = Paint.Style.FILL
    }
    canvas.drawCircle(cx, cy, (radius - 2.5f * density / 2f).coerceAtLeast(4f), fillPaint)
    return bitmap.toDrawable(context.resources)
}

private data class MapRenderState(
    val readingsCount: Int,
    val lastTimestamp: Long?,
    val readingsHash: Int,
    val hasLocationPermission: Boolean
)
