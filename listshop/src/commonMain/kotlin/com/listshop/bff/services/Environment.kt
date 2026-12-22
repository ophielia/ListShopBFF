package com.listshop.bff.services

interface Environment {
    fun networkAvailable()
    fun networkLost()
    fun networkChanged()
    fun enterForeground()
    fun enterBackground()
}
