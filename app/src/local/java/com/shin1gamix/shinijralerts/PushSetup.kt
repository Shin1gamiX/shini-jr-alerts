package com.shin1gamix.shinijralerts

object PushSetup {
    val configured: Boolean = false

    fun register(onFailure: () -> Unit) = onFailure()
}
