package dev.amtx.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlatformDeviceParserTest {
    @Test
    fun mediaTekPermissionDiscoveryUsesOnlySupportedBootIdentities() {
        val brom = listOf(0x0E8D to 0x0003, 0x0FCE to 0xF200, 0x0FCE to 0xD1E9,
            0x0FCE to 0xD1E2, 0x0FCE to 0xD1EC, 0x0FCE to 0xD1DD)
        val preloader = listOf(0x0E8D to 0x6000, 0x0E8D to 0x2000, 0x0E8D to 0x20FF,
            0x0E8D to 0x3000, 0x1004 to 0x6000, 0x22D9 to 0x0006)
        for ((expectedMode, identities) in listOf(0 to brom, 1 to preloader)) {
            for ((vendor, product) in identities) {
                assertEquals(expectedMode, MediaTekUsbIds.protocolMode(vendor, product))
                val device = UsbDeviceMapper.toDeviceInfo(
                    UsbDeviceDescriptor("usb", vendor, product, null, null, false))
                assertEquals(DeviceMode.PRELOADER, device.mode)
                assertEquals("permission required", device.state)
            }
        }
        for (product in listOf(0x2001, 0x201D, 0xFFFF)) {
            assertEquals(null, MediaTekUsbIds.protocolMode(0x0E8D, product))
            assertEquals(DeviceMode.UNKNOWN, UsbDeviceMapper.toDeviceInfo(
                UsbDeviceDescriptor("usb", 0x0E8D, product, null, null, false)).mode)
        }
    }

    @Test
    fun explicitAndroidInterfacesTakePrecedenceOverBootIdentity() {
        for (mode in listOf(DeviceMode.ADB, DeviceMode.FASTBOOT)) {
            assertEquals(mode, UsbDeviceMapper.toDeviceInfo(
                UsbDeviceDescriptor("usb", 0x0E8D, 0x0003, null, null, false, mode)).mode)
        }
    }

    @Test
    fun mapsUsbHostPermissionWithoutHidingConnectedMediaTekDevice() {
        val preloader = UsbDeviceMapper.toDeviceInfo(UsbDeviceDescriptor(
            id = "/dev/bus/usb/001/002", vendorId = 0x0E8D, productId = 0x0003,
            manufacturer = "MediaTek", product = "Preloader", permissionGranted = false,
        ))
        assertEquals(DeviceMode.PRELOADER, preloader.mode)
        assertEquals("permission required", preloader.state)
        assertTrue(preloader.connected)

        val generic = UsbDeviceMapper.toDeviceInfo(UsbDeviceDescriptor(
            id = "usb-1", vendorId = 0x18D1, productId = 0x4EE7,
            manufacturer = "Google", product = null, permissionGranted = true,
        ))
        assertEquals(DeviceMode.UNKNOWN, generic.mode)
        assertEquals("Google", generic.product)
        assertTrue(generic.connected)
    }

    @Test
    fun preservesAdbStatesAndMarksOnlyUsableTransportsConnected() {
        val output = "List of devices attached\nserial-one device product:demo model:phone\nserial-two unauthorized usb:1\n"
        val devices = PlatformDeviceParser.adb(output)
        assertEquals(2, devices.size)
        assertEquals("serial-one", devices[0].id)
        assertEquals("demo", devices[0].product)
        assertEquals(DeviceMode.ADB, devices[0].mode)
        assertEquals(true, devices[0].connected)
        assertEquals("unauthorized", devices[1].state)
        assertEquals(false, devices[1].connected)
    }

    @Test
    fun parsesManyFastbootRowsAndSkipsNoise() {
        val rows = (0 until 200).joinToString("\n") { "serial_" + it + " fastboot" }
        val devices = PlatformDeviceParser.fastboot("noise\n" + rows)
        assertEquals(200, devices.size)
        devices.forEachIndexed { index, device -> assertEquals("serial_" + index, device.id) }
    }

    @Test
    fun parsesGeneratedAdbStateAndMetadataMatrix() {
        val states = listOf("device", "unauthorized", "offline", "recovery", "rescue", "sideload", "no permissions")
        val rows = (0 until 240).map { index ->
            val state = states[index % states.size]
            "serial-$index $state product:product-$index model:model-$index"
        }
        val devices = PlatformDeviceParser.adb("List of devices attached\n" + rows.joinToString("\n"))
        assertEquals(240, devices.size)
        devices.forEachIndexed { index, device ->
            val expectedState = states[index % states.size]
            assertEquals("serial-$index", device.id)
            assertEquals("product-$index", device.product)
            assertEquals(expectedState, device.state)
            assertEquals(expectedState in setOf("device", "recovery", "rescue", "sideload"), device.connected)
        }
    }

    @Test
    fun rejectsMalformedAndUnknownDeviceRows() {
        val input = "List of devices attached\n" +
            "\n" +
            "only-serial\n" +
            "serial strange-state product:demo\n" +
            "device product:missing-serial\n" +
            "serial-two offline\n"
        val devices = PlatformDeviceParser.adb(input)
        assertEquals(listOf("serial-two"), devices.map { it.id })
        assertEquals(false, devices.single().connected)
    }

    @Test
    fun adbRowsDoNotDependOnAHeaderOrDaemonStartupNoise() {
        val rows = "serial-one device product:demo\r\nserial-two rescue product:recovery\r\n"
        for (prefix in listOf("", "List of devices attached\r\n", "* daemon not running; starting now at tcp:localhost:5038\r\n* daemon started successfully\r\nList of devices attached\r\n")) {
            val devices = PlatformDeviceParser.adb(prefix + rows)
            assertEquals(listOf("serial-one", "serial-two"), devices.map { it.id })
            assertEquals(listOf("device", "rescue"), devices.map { it.state })
            assertTrue(devices.all { it.connected })
        }
    }

    @Test
    fun parsesFastbootProductMetadataAcrossGeneratedRows() {
        val rows = (0 until 180).joinToString("\n") { "fb-$it fastboot product:board-$it" }
        val devices = PlatformDeviceParser.fastboot(rows)
        assertEquals(180, devices.size)
        devices.forEachIndexed { index, device ->
            assertEquals("fb-$index", device.id)
            assertEquals("board-$index", device.product)
            assertEquals(DeviceMode.FASTBOOT, device.mode)
        }
    }

    @Test
    fun usbHostDevicesRemainConnectedWhilePermissionIsPending() {
        val device = UsbDeviceMapper.toDeviceInfo(
            UsbDeviceDescriptor("/dev/bus/usb/001/002", 0x0E8D, 0x0003, "MediaTek", null, false)
        )
        assertTrue(device.connected)
        assertEquals("permission required", device.state)
        assertEquals(DeviceMode.PRELOADER, device.mode)
    }


    @Test
    fun mapperUsesDetectedUsbFastbootMode() {
        val fastboot = UsbDeviceMapper.toDeviceInfo(
            UsbDeviceDescriptor("usb-fastboot", 0x18D1, 0x4EE0, "Google", "Bootloader", true, DeviceMode.FASTBOOT)
        )
        assertEquals(DeviceMode.FASTBOOT, fastboot.mode)
        assertEquals("permission granted", fastboot.state)
    }

}
