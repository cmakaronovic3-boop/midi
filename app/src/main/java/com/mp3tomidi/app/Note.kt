package com.mp3tomidi.app

data class Note(val midi: Int, val startSec: Double, val endSec: Double, val velocity: Int)
