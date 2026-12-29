package com.vpegs.ms.vpn.engine

/**
 * Ordered VPN lifecycle states (v2rayNG-style, single active transition).
 */
enum class ConnectionState {
    DISCONNECTED,
    PREPARING,
    WAITING_VPN_PERMISSION,
    STARTING_CORE,
    WAITING_CORE_READY,
    STARTING_TUNNEL,
    CHECKING_CONNECTION,
    CONNECTED,
    RECONNECTING,
    STOPPING,
    ERROR;

    val isActive: Boolean
        get() = this == CONNECTED || this == CHECKING_CONNECTION || this == RECONNECTING

    val isBusy: Boolean
        get() = this == PREPARING || this == STARTING_CORE || this == WAITING_CORE_READY ||
            this == STARTING_TUNNEL || this == CHECKING_CONNECTION || this == STOPPING ||
            this == RECONNECTING
}
