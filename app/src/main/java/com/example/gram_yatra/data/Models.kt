package com.example.gram_yatra.data

import java.time.LocalDateTime

data class Stop(
    val id: String,
    val name: String,
    val avgTravelTimeFromPrev: Int,
    val instruction: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0
)

data class BusRoute(
    val id: String,
    val name: String,
    val origin: String,
    val destination: String,
    val stops: List<Stop>,
    val busNumber: String = ""
)

enum class PingType {
    PASSED_ME, ON_BOARD
}

data class BusPing(
    val routeId: String,
    val stopId: String,
    val stopName: String,
    val timestamp: LocalDateTime,
    val reporterName: String,
    val type: PingType
)

enum class AlertType {
    GENERAL, CANCELLATION, DELAY
}

data class BusAlert(
    val id: String,
    val message: String,
    val timestamp: LocalDateTime,
    val type: AlertType = AlertType.GENERAL
)

data class Booking(
    val id: String,
    val userId: String,
    val routeId: String,
    val stopId: String,
    val stopName: String,
    val timestamp: LocalDateTime
)
