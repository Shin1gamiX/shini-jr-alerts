package com.shin1gamix.shinijralerts

object PushSetup {
    val configured: Boolean = false

    fun requestToken(onResult: (String?) -> Unit) = onResult(null)
}
