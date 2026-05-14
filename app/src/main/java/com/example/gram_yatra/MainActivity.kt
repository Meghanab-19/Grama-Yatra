package com.example.gram_yatra

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.gram_yatra.data.*
import com.example.gram_yatra.ui.MainViewModel
import com.example.gram_yatra.ui.Screen
import com.example.gram_yatra.ui.theme.GramYatraTheme
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState
import kotlinx.coroutines.flow.collectLatest
import java.time.Duration
import java.time.LocalDateTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GramYatraTheme {
                MainContainer()
            }
        }
    }
}

@Composable
fun MainContainer(viewModel: MainViewModel = viewModel()) {
    val currentScreen by viewModel.currentScreen.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessage.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF8FAFC)) {
        Box {
            when (val screen = currentScreen) {
                is Screen.Auth -> AuthScreen(onSignIn = { viewModel.onSignInSuccess() })
                is Screen.RouteSelection -> RouteSelectionScreen(viewModel)
                is Screen.LiveView -> LiveViewScreen(screen.route, viewModel)
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
            )
        }
    }
}

@Composable
fun AuthScreen(onSignIn: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.DirectionsBus, null, modifier = Modifier.size(100.dp), tint = Color.Black)
        Spacer(modifier = Modifier.height(32.dp))
        Text("Grama-Yatri", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold, color = Color.Black)
        Text("Community transit log", color = Color.Gray, modifier = Modifier.padding(top = 8.dp), textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(64.dp))
        Button(
            onClick = onSignIn,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color.Black),
            shape = RoundedCornerShape(16.dp)
        ) {
            Icon(Icons.Default.AccountCircle, null)
            Spacer(modifier = Modifier.width(12.dp))
            Text("Login / Register", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteSelectionScreen(viewModel: MainViewModel) {
    val routes by viewModel.routes.collectAsState()
    val isSeeding by viewModel.isSeeding.collectAsState()

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text("Select Route", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = Color.Black, titleContentColor = Color.White)
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Available Routes", style = MaterialTheme.typography.titleMedium, color = Color.Gray, modifier = Modifier.weight(1f))
                if (isSeeding) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.Black)
                } else {
                    TextButton(onClick = { viewModel.seedData() }) {
                        Text("Seed Firestore", fontSize = 12.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            
            LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                items(routes) { route ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.selectRoute(route) },
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        elevation = CardDefaults.cardElevation(2.dp)
                    ) {
                        Row(modifier = Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Route, null, tint = Color.Black)
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text(route.name, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                Text("${route.origin} → ${route.destination}", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LiveViewScreen(route: BusRoute, viewModel: MainViewModel) {
    val alerts by viewModel.alerts.collectAsState()
    val lastPing by viewModel.lastPing.collectAsState()
    val bookings by viewModel.userBookings.collectAsState()
    val waitingCounts by viewModel.waitingCounts.collectAsState()
    var showMap by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(route.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Live Tracker • Bus ${route.busNumber}", style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { viewModel.goBackToRouteSelection() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White)
                    }
                },
                actions = {
                    IconButton(onClick = { showMap = !showMap }) {
                        Icon(if (showMap) Icons.AutoMirrored.Filled.List else Icons.Default.Map, contentDescription = "Toggle Map", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Black, titleContentColor = Color.White)
            )
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding).fillMaxSize().padding(horizontal = 16.dp)) {
            alerts.firstOrNull()?.let { alert ->
                AlertBanner(alert.message)
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (showMap) {
                Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                    MapSection(route = route, lastPing = lastPing)
                }
            } else {
                if (lastPing != null && lastPing!!.routeId == route.id) {
                    StatusCard(lastPing!!)
                } else {
                    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("No live updates. Be the first to report!", modifier = Modifier.padding(16.dp).fillMaxWidth(), color = Color.Gray, textAlign = TextAlign.Center)
                    }
                }

                if (bookings.isNotEmpty()) {
                    Text("Your Active Reservations", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    LazyColumn(modifier = Modifier.heightIn(max = 140.dp)) {
                        items(bookings) { booking -> BookingItem(booking, onCancel = { viewModel.cancelBooking(booking.id) }) }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }

                Text("Interactive Timeline", fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(bottom = 8.dp))
                LazyColumn(modifier = Modifier.weight(1f)) {
                    itemsIndexed(route.stops) { index, stop ->
                        TimelineItem(
                            stop = stop,
                            isFirst = index == 0,
                            isLast = index == route.stops.lastIndex,
                            eta = viewModel.calculateETA(route, stop),
                            expectedTime = "", 
                            isCurrent = lastPing?.stopId == stop.id && lastPing?.routeId == route.id,
                            waitingCount = waitingCounts[stop.id] ?: 0,
                            onPing = { type -> viewModel.pingBus(route, stop, type) },
                            onBook = { viewModel.bookStop(route, stop) }
                        )
                    }
                }
            }

            Row(modifier = Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { viewModel.reportAlert("Evening bus cancelled", AlertType.CANCELLATION) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color.Red), shape = RoundedCornerShape(8.dp)) { Text("Report Cancel", fontSize = 11.sp) }
                Button(onClick = { viewModel.reportAlert("Significant traffic delay", AlertType.DELAY) }, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)), shape = RoundedCornerShape(12.dp)) { Text("Report Delay", fontSize = 11.sp) }
            }
        }
    }
}

@Composable
fun MapSection(route: BusRoute, lastPing: BusPing?) {
    val firstStop = route.stops.firstOrNull() ?: return
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(LatLng(firstStop.latitude, firstStop.longitude), 11f)
    }

    Box(modifier = Modifier.fillMaxSize().padding(vertical = 8.dp)) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState
        ) {
            route.stops.forEach { stop ->
                Marker(
                    state = MarkerState(position = LatLng(stop.latitude, stop.longitude)),
                    title = stop.name,
                    snippet = stop.instruction
                )
            }

            if (lastPing != null && lastPing.routeId == route.id) {
                val currentStop = route.stops.find { it.id == lastPing.stopId }
                if (currentStop != null) {
                    Marker(
                        state = MarkerState(position = LatLng(currentStop.latitude, currentStop.longitude)),
                        title = "BUS CURRENT POSITION",
                        snippet = "Reported by ${lastPing.reporterName}",
                    )
                }
            }
        }
    }
}

@Composable
fun StatusCard(ping: BusPing) {
    val relativeTime = remember(ping.timestamp) { formatRelativeTime(ping.timestamp) }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(2.dp, Color.Red)) {
        Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            PulseIndicator()
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text("Bus at ${ping.stopName}", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Text("Reported by ${ping.reporterName} • $relativeTime", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
    }
}

@Composable
fun PulseIndicator() {
    val infiniteTransition = rememberInfiniteTransition(label = "pulse")
    val scale by infiniteTransition.animateFloat(
        initialValue = 0.8f, targetValue = 1.3f,
        animationSpec = infiniteRepeatable(animation = tween(1000), repeatMode = RepeatMode.Reverse), label = "pulse"
    )
    Box(modifier = Modifier.size(16.dp), contentAlignment = Alignment.Center) {
        Box(modifier = Modifier.size(16.dp).alpha(0.3f).background(Color.Red, CircleShape))
        Box(modifier = Modifier.size(10.dp * scale).background(Color.Red, CircleShape))
    }
}

@Composable
fun TimelineItem(
    stop: Stop, isFirst: Boolean, isLast: Boolean, eta: String, expectedTime: String, isCurrent: Boolean,
    waitingCount: Int, onPing: (PingType) -> Unit, onBook: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(40.dp)) {
            Box(modifier = Modifier.width(2.dp).weight(1f).background(if (isFirst) Color.Transparent else Color.LightGray))
            Box(modifier = Modifier.size(if (isCurrent) 18.dp else 12.dp).background(if (isCurrent) Color.Red else Color.LightGray, CircleShape))
            Box(modifier = Modifier.width(2.dp).weight(1f).background(if (isLast) Color.Transparent else Color.LightGray))
        }
        Card(modifier = Modifier.padding(vertical = 4.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row {
                    Text(stop.name, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (eta != "--") Surface(color = Color(0xFFEFF6FF), shape = RoundedCornerShape(8.dp)) {
                        Text(eta, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = Color(0xFF2563EB), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
                Text("👥 $waitingCount community waiting", fontSize = 11.sp, color = Color.Gray)
                Row(modifier = Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onBook, shape = RoundedCornerShape(8.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Book", fontSize = 10.sp) }
                    OutlinedButton(onClick = { onPing(PingType.PASSED_ME) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Arrived", fontSize = 10.sp) }
                }
            }
        }
    }
}

@Composable
fun BookingItem(booking: Booking, onCancel: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF0FDF4)), shape = RoundedCornerShape(12.dp)) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, null, tint = Color(0xFF16A34A), modifier = Modifier.size(20.dp))
            Text("Confirmed for ${booking.stopName}", modifier = Modifier.weight(1f).padding(start = 8.dp), fontSize = 12.sp, color = Color(0xFF166534))
            TextButton(onClick = onCancel) { Text("Cancel", color = Color.Red, fontSize = 11.sp) }
        }
    }
}

@Composable
fun AlertBanner(message: String) {
    Surface(color = Color(0xFFFEF2F2), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, Color.Red.copy(alpha = 0.2f))) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, null, tint = Color.Red, modifier = Modifier.size(20.dp))
            Text(message, color = Color.Red, modifier = Modifier.padding(start = 8.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp)
        }
    }
}

fun formatRelativeTime(timestamp: LocalDateTime): String {
    val duration = Duration.between(timestamp, LocalDateTime.now())
    val minutes = duration.toMinutes()
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        else -> "${minutes / 60}h ago"
    }
}
