package com.chesscoach

import org.junit.Assert.*
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class ShopRegionCalibrationSecureStoreTest {
    @Test fun hmacRejectsPayloadAndSignatureTampering() {
        val key = SecretKeySpec(ByteArray(32) { (it + 1).toByte() }, "HmacSHA256")
        val payload = """{"calibrationId":"device-profile","slotCentersX":[0.1,0.3,0.5,0.7,0.9]}"""
        val signature = ShopRegionCalibrationMac.sign(payload, key)!!
        assertTrue(ShopRegionCalibrationMac.verify(payload, signature, key))
        assertFalse(ShopRegionCalibrationMac.verify(payload + " ", signature, key))
        val altered = signature.clone().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertFalse(ShopRegionCalibrationMac.verify(payload, altered, key))
    }

    @Test fun authenticatedDecodeAloneCanRestoreTrust() {
        val points = listOf(0.22f, 0.36f, 0.50f, 0.64f, 0.78f).map {
            com.chesscoach.automation.agent.NormalizedPoint(it, 0.38f)
        }
        val profile = ShopRegionCalibrationFactory.fromTapPoints(points, "1.15.36", 1280, 576, "mac-test")!!
        val json = ShopRegionCalibrationCodec.encode(profile)
        assertFalse(ShopRegionCalibrationCodec.decode(json)!!.verifiedOnDevice)
        assertTrue(ShopRegionCalibrationCodec.decodeAuthenticated(json)!!.verifiedOnDevice)
    }
}
