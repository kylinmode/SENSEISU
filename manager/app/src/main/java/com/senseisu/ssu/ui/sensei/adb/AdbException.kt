package com.senseisu.ssu.ui.sensei.adb

open class AdbException : Exception {

    constructor(cause: Throwable) : super(cause)
    constructor(message: String) : super(message)
    constructor()
}

class AdbInvalidPairingCodeException : AdbException()

class AdbKeyException(cause: Throwable) : AdbException(cause)

