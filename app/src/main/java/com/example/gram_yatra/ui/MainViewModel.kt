package com.example.gram_yatra.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.gram_yatra.data.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MemoryCacheSettings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.tasks.await
import java.time.Duration
import java.time.LocalDateTime
import java.util.*

sealed class Screen {
    data object Auth : Screen()
    data object RouteSelection : Screen()
    data class LiveView(val route: BusRoute) : Screen()
}

class MainViewModel : ViewModel() {

    private val auth by lazy { FirebaseAuth.getInstance() }
    private val db by lazy { 
        FirebaseFirestore.getInstance().apply {
            // Memory-only cache to prevent emulator disk I/O hangs
            val settings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build())
                .build()
            firestoreSettings = settings
        }
    }
    
    private val activeListeners = mutableMapOf<String, ListenerRegistration>()

    private val _currentTime = MutableStateFlow(LocalDateTime.now())
    val currentTime: StateFlow<LocalDateTime> = _currentTime.asStateFlow()

    private val _currentScreen = MutableStateFlow<Screen>(Screen.Auth)
    val currentScreen: StateFlow<Screen> = _currentScreen.asStateFlow()

    private val _routes = MutableStateFlow<List<BusRoute>>(getMockRoutes())
    val routes: StateFlow<List<BusRoute>> = _routes.asStateFlow()

    private val _lastPing = MutableStateFlow<BusPing?>(null)
    val lastPing: StateFlow<BusPing?> = _lastPing.asStateFlow()

    private val _alerts = MutableStateFlow<List<BusAlert>>(emptyList())
    val alerts: StateFlow<List<BusAlert>> = _alerts.asStateFlow()

    private val _userBookings = MutableStateFlow<List<Booking>>(emptyList())
    val userBookings: StateFlow<List<Booking>> = _userBookings.asStateFlow()

    private val _waitingCounts = MutableStateFlow<Map<String, Int>>(emptyMap())
    val waitingCounts: StateFlow<Map<String, Int>> = _waitingCounts.asStateFlow()

    private val _snackbarMessage = MutableSharedFlow<String>()
    val snackbarMessage: SharedFlow<String> = _snackbarMessage.asSharedFlow()

    private val _isSeeding = MutableStateFlow(false)
    val isSeeding: StateFlow<Boolean> = _isSeeding.asStateFlow()

    init {
        startETATicker()
        viewModelScope.launch(Dispatchers.Main) {
            if (auth.currentUser != null) {
                _currentScreen.value = Screen.RouteSelection
            }
            // Initialize Firestore connection
            try {
                listenToRoutes()
                listenToGlobalAlerts()
            } catch (e: Exception) {
                Log.e("GramYatra", "Init failed: ${e.message}")
            }
        }
    }

    private fun startETATicker() {
        viewModelScope.launch {
            while (true) {
                _currentTime.value = LocalDateTime.now()
                delay(30000)
            }
        }
    }

    private fun listenToRoutes() {
        activeListeners["routes"]?.remove()
        db.collection("routes").addSnapshotListener { snapshot, error ->
            if (error != null) {
                handleFirestoreError(error)
                return@addSnapshotListener
            }
            
            viewModelScope.launch(Dispatchers.Default) {
                val routeList = snapshot?.documents?.mapNotNull { doc ->
                    try {
                        val stops = (doc.get("stops") as? List<*>)?.mapNotNull { item ->
                            val map = item as? Map<*, *> ?: return@mapNotNull null
                            Stop(
                                id = map["id"] as? String ?: "",
                                name = map["name"] as? String ?: "",
                                avgTravelTimeFromPrev = (map["avgTravelTimeFromPrev"] as? Long ?: 0L).toInt(),
                                instruction = map["instruction"] as? String ?: "",
                                latitude = map["latitude"] as? Double ?: 0.0,
                                longitude = map["longitude"] as? Double ?: 0.0
                            )
                        } ?: emptyList()
                        BusRoute(doc.id, doc.getString("name") ?: "", doc.getString("origin") ?: "", doc.getString("destination") ?: "", stops, doc.getString("busNumber") ?: "")
                    } catch (e: Exception) { null }
                } ?: emptyList()
                
                if (routeList.isNotEmpty()) {
                    _routes.value = routeList
                }
            }
        }?.let { activeListeners["routes"] = it }
    }

    private fun listenToGlobalAlerts() {
        activeListeners["alerts"]?.remove()
        db.collection("alerts").addSnapshotListener { snapshot, error ->
            if (error != null) return@addSnapshotListener
            val alertList = snapshot?.documents?.mapNotNull { doc ->
                BusAlert(doc.id, doc.getString("message") ?: "", LocalDateTime.now())
            } ?: emptyList()
            _alerts.value = alertList
        }?.let { activeListeners["alerts"] = it }
    }

    private fun handleFirestoreError(error: FirebaseFirestoreException) {
        Log.e("GramYatra", "Firestore Error: ${error.message}")
        if (error.code == FirebaseFirestoreException.Code.NOT_FOUND || error.message?.contains("does not exist") == true) {
            viewModelScope.launch { _snackbarMessage.emit("Database configuration issue. Check Console.") }
        }
    }

    fun seedData() {
        if (_isSeeding.value) return
        _isSeeding.value = true

        viewModelScope.launch {
            try {
                val route = getMockRoutes().first()
                val routeData = hashMapOf(
                    "name" to route.name, 
                    "origin" to route.origin, 
                    "destination" to route.destination,
                    "busNumber" to route.busNumber,
                    "stops" to route.stops.map { stop ->
                        hashMapOf(
                            "id" to stop.id, 
                            "name" to stop.name, 
                            "avgTravelTimeFromPrev" to stop.avgTravelTimeFromPrev, 
                            "instruction" to stop.instruction, 
                            "latitude" to stop.latitude, 
                            "longitude" to stop.longitude
                        )
                    }
                )

                // 15-second fail-safe timeout
                withTimeout(15000) {
                    withContext(Dispatchers.IO) {
                        db.collection("routes").document(route.id).set(routeData).await()
                    }
                }
                
                _snackbarMessage.emit("Success: Data Synced with Firebase!")
                listenToRoutes()
            } catch (e: Exception) {
                val msg = if (e is TimeoutCancellationException) "Connection Timeout: Check network." else e.localizedMessage ?: "Sync Error"
                Log.e("GramYatra", "Seed failed: $msg")
                _snackbarMessage.emit(msg)
            } finally {
                _isSeeding.value = false
            }
        }
    }

    fun onSignInSuccess() { 
        _currentScreen.value = Screen.RouteSelection 
        listenToRoutes()
        listenToGlobalAlerts()
    }

    fun selectRoute(route: BusRoute) {
        _currentScreen.value = Screen.LiveView(route)
        activeListeners["pings"]?.remove()
        db.collection("active_pings").whereEqualTo("routeId", route.id).limit(1).addSnapshotListener { snapshot, _ ->
            snapshot?.documents?.firstOrNull()?.let { doc ->
                _lastPing.value = BusPing(route.id, doc.getString("stopId") ?: "", doc.getString("stopName") ?: "", LocalDateTime.now(), doc.getString("reporterName") ?: "User", try { PingType.valueOf(doc.getString("type") ?: "PASSED_ME") } catch(e: Exception) { PingType.PASSED_ME })
            }
        }?.let { activeListeners["pings"] = it }
    }

    fun pingBus(route: BusRoute, stop: Stop, type: PingType) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                db.collection("active_pings").add(hashMapOf("routeId" to route.id, "stopId" to stop.id, "stopName" to stop.name, "reporterName" to (auth.currentUser?.displayName ?: "Guest"), "type" to type.name, "timestamp" to com.google.firebase.Timestamp.now()))
            } catch (e: Exception) { }
        }
    }

    fun bookStop(route: BusRoute, stop: Stop) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                db.collection("bookings").add(hashMapOf("userId" to (auth.currentUser?.uid ?: "Mock"), "routeId" to route.id, "stopId" to stop.id, "stopName" to stop.name, "timestamp" to com.google.firebase.Timestamp.now()))
            } catch (e: Exception) { }
        }
    }

    fun cancelBooking(bookingId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try { db.collection("bookings").document(bookingId).delete() } catch (e: Exception) { }
        }
    }

    fun reportAlert(message: String, type: AlertType = AlertType.GENERAL) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                db.collection("alerts").add(hashMapOf("message" to message, "type" to type.name, "timestamp" to com.google.firebase.Timestamp.now()))
            } catch (e: Exception) { }
        }
    }

    fun calculateETA(route: BusRoute, targetStop: Stop, lastPing: BusPing?, now: LocalDateTime): String {
        val ping = lastPing ?: return "--"
        if (ping.routeId != route.id) return "--"
        val pingIdx = route.stops.indexOfFirst { it.id == ping.stopId }
        val targetIdx = route.stops.indexOfFirst { it.id == targetStop.id }
        if (pingIdx == -1 || targetIdx <= pingIdx) return if (targetIdx < pingIdx && targetIdx != -1) "Passed" else "--"
        var travelTime = 0
        for (i in (pingIdx + 1)..targetIdx) travelTime += route.stops[i].avgTravelTimeFromPrev
        val remaining = (travelTime - Duration.between(ping.timestamp, now).toMinutes()).coerceAtLeast(0)
        return if (remaining <= 0) "Arriving" else "${remaining}m"
    }

    private fun getMockRoutes(): List<BusRoute> {
        return listOf(BusRoute("R1", "Bengaluru Rural Express", "Devanahalli", "Nelamangala", listOf(
            Stop("S1", "Devanahalli", 0, "Near Bus Stand", 13.2484, 77.7126),
            Stop("S2", "Doddaballapur", 25, "Opposite Railway Station", 13.2925, 77.5432),
            Stop("S3", "Hosakote", 30, "Near Town Circle", 13.0726, 77.7981),
            Stop("S4", "Nelamangala", 35, "Main Junction", 13.0970, 77.3917)
        ), "KA-43-F-5678"))
    }

    override fun onCleared() {
        super.onCleared()
        activeListeners.values.forEach { it.remove() }
    }

    fun goBackToRouteSelection() { _currentScreen.value = Screen.RouteSelection }
}
