package org.opendroneid.broadcast

/** A point on Earth, with altitude above the WGS84 ellipsoid when known. */
data class Position(val latitude: Double, val longitude: Double, val altitudeM: Double? = null)
