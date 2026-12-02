package com.mobilebot.ecosystem

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StellarTestnetClientTest {

    @Test
    fun `StrKey codec generates and validates Stellar G and S keys with CRC-16`() {
        val kp = StellarAddressCodec.generateKeypair()
        assertTrue(kp.publicKey.startsWith("G"))
        assertEquals(56, kp.publicKey.length)
        assertTrue(kp.secretSeed.startsWith("S"))
        assertEquals(56, kp.secretSeed.length)
        assertTrue(StellarAddressCodec.isValidPublicKey(kp.publicKey))
        assertTrue(StellarAddressCodec.isValidSecretSeed(kp.secretSeed))

        // Corrupted checksum must fail
        val tampered = kp.publicKey.dropLast(1) + if (kp.publicKey.last() == 'A') 'B' else 'A'
        assertFalse(StellarAddressCodec.isValidPublicKey(tampered))
    }

    @Test
    fun `fetchAccountSnapshot parses XLM, Testnet USDC balance, trustline, and builds SEP-0007 pay URI`() = runTest {
        val kp = StellarAddressCodec.generateKeypair()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                return when {
                    path == "/accounts/${kp.publicKey}" -> MockResponse().setBody(
                        """
                        {
                          "sequence": "123456789",
                          "balances": [
                            { "asset_type": "native", "balance": "9999.5000000" },
                            {
                              "asset_type": "credit_alphanum4",
                              "asset_code": "USDC",
                              "asset_issuer": "${StellarTestnetClient.TESTNET_USDC_ISSUER}",
                              "balance": "42.7500000"
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                    path.startsWith("/accounts/${kp.publicKey}/payments") -> MockResponse().setBody(
                        """
                        {
                          "_embedded": {
                            "records": [
                              {
                                "id": "9001",
                                "type": "payment",
                                "amount": "12.5000000",
                                "asset_type": "credit_alphanum4",
                                "asset_code": "USDC",
                                "from": "GAAZI4TCR3TY5OJHCTJC2A4QSY6CJWJH5IAJTGKIN2ER7LBNVKOCCWN7",
                                "to": "${kp.publicKey}",
                                "created_at": "2026-12-02T12:00:00Z"
                              }
                            ]
                          }
                        }
                        """.trimIndent()
                    )
                    path.startsWith("/?addr=${kp.publicKey}") -> MockResponse().setBody("""{"successful":true}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        try {
            val base = server.url("/").toString().trimEnd('/')
            val client = StellarTestnetClient(
                horizonBaseUrl = base,
                friendbotBaseUrl = base,
                allowLoopbackForTest = true,
            )
            val fundRes = client.fundTestnetAccount(kp.publicKey)
            assertTrue(fundRes.isSuccess)

            val snap = client.fetchAccountSnapshot(kp.publicKey).getOrThrow()
            assertTrue(snap.existsOnTestnet)
            assertTrue(snap.hasUsdcTrustline)
            assertEquals("9999.5000000", snap.xlmBalance)
            assertEquals("42.7500000", snap.usdcBalance)
            assertEquals(1, snap.recentPayments.size)
            assertEquals("USDC", snap.recentPayments.first().assetCode)

            val sep7Ok = client.buildSep7UsdcPayUri(kp.publicKey, 10.5, memo = "Cafe", maxAllowedUsdc = 25.0).getOrThrow()
            assertTrue(sep7Ok.startsWith("web+stellar:pay?destination=${kp.publicKey}&amount=10.50&asset_code=USDC"))
            assertTrue("memo=Cafe" in sep7Ok)

            val sep7OverLimit = client.buildSep7UsdcPayUri(kp.publicKey, 50.0, maxAllowedUsdc = 25.0)
            assertTrue(sep7OverLimit.isFailure)
        } finally {
            server.shutdown()
        }
    }
}
