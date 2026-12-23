package com.music.ortol.shared.deviceconnect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeviceConnectQrTest {
    @Test
    fun payloadRoundTripsToTheConnectByAddressForm() {
        assertEquals("192.168.43.1:41234", parseDeviceConnectQr(deviceConnectQrPayload("192.168.43.1", 41234)))
        assertEquals("[fe80::1]:9999", parseDeviceConnectQr(deviceConnectQrPayload("fe80::1", 9999)))
        assertEquals("10.0.0.2:80", parseDeviceConnectQr("  ORTOL-CONNECT:10.0.0.2:80\n"))
    }

    @Test
    fun otherCodesAreRejected() {
        assertNull(parseDeviceConnectQr("https://example.com"))
        assertNull(parseDeviceConnectQr("192.168.1.5:41234"))
        assertNull(parseDeviceConnectQr("ortol-connect:not an address"))
        assertNull(parseDeviceConnectQr("ortol-connect:192.168.1.5:99999"))
    }
}
