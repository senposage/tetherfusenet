package io.github.senposage.wireguardtether.wireguard

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PairingProtocolTest {
  @get:Rule val temp = TemporaryFolder()

  @Test
  fun codePinsTlsAndCarriesEnrollmentWithoutTransmittingPrivateKeys() {
    val keyStore = createIdentity()
    val code = PairingProtocol.issuePin()
    val pin = PairingProtocol.certificatePin(keyStore.getCertificate("test") as X509Certificate)
    assertTrue(PairingProtocol.isPin(code))
    val keyManagers =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
          init(keyStore, PASSWORD.toCharArray())
        }
    val ssl = SSLContext.getInstance("TLS").apply { init(keyManagers.keyManagers, null, null) }
    val clientKey = Base64.getEncoder().encodeToString(ByteArray(32) { 17 })
    val serverKey = Base64.getEncoder().encodeToString(ByteArray(32) { 42 })
    val companionDetails = PairingProtocol.DeviceDetails("Test companion")
    val phoneDetails = PairingProtocol.DeviceDetails("Test phone")
    val loopback = InetAddress.getLoopbackAddress()
    val executor = Executors.newSingleThreadExecutor()
    try {
      ssl.serverSocketFactory.createServerSocket(0, 1, loopback).use { listener ->
        val serve = executor.submit {
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            val output = DataOutputStream(peer.outputStream)
            val request =
                readRequest(DataInputStream(peer.inputStream), output, pin) { code }
                    as PairingProtocol.Request.Enroll
            assertEquals(clientKey, request.publicKey)
            assertTrue(request.supportsAssignedAddress)
            assertEquals(companionDetails, request.details)
            PairingProtocol.writeResponse(output, PairingProtocol.Response(serverKey, 261, phoneDetails))
          }
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            val output = DataOutputStream(peer.outputStream)
            val enrollment =
                readRequest(DataInputStream(peer.inputStream), output, pin) { code }
                    as PairingProtocol.Request.Enroll
            assertEquals(clientKey, enrollment.publicKey)
            assertTrue(enrollment.supportsAssignedAddress)
            PairingProtocol.writeResponse(output, PairingProtocol.Response(serverKey, 260))
          }
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            val output = DataOutputStream(peer.outputStream)
            val enrollment =
                readRequest(DataInputStream(peer.inputStream), output, pin) { code }
                    as PairingProtocol.Request.Enroll
            assertFalse(enrollment.supportsAssignedAddress)
            PairingProtocol.writeResponse(output, PairingProtocol.Response(serverKey))
          }
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            val output = DataOutputStream(peer.outputStream)
            val probe =
                readRequest(DataInputStream(peer.inputStream), output, pin) { null }
                    as PairingProtocol.Request.Probe
            assertEquals(clientKey, probe.publicKey)
            PairingProtocol.writeResponse(output, PairingProtocol.Response(serverKey))
          }
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            val output = DataOutputStream(peer.outputStream)
            val details =
                readRequest(DataInputStream(peer.inputStream), output, pin) { null }
                    as PairingProtocol.Request.Details
            assertEquals(clientKey, details.publicKey)
            assertEquals("Test companion", details.deviceName)
            PairingProtocol.writeResponse(
                output, PairingProtocol.Response(serverKey, details = PairingProtocol.DeviceDetails("Test phone")),
            )
          }
          listener.accept().use { peer ->
            peer.soTimeout = 8000
            assertThrows(PairingProtocol.Rejected::class.java) {
              readRequest(
                  DataInputStream(peer.inputStream),
                  DataOutputStream(peer.outputStream),
                  pin,
              ) {
                code
              }
            }
          }
          listener.accept().use { peer ->
            peer.soTimeout = 4000
            assertThrows(IOException::class.java) { (peer as SSLSocket).startHandshake() }
          }
        }
        PairingProtocol.enrollmentTls()
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              assertEquals(
                  PairingProtocol.Response(serverKey, 261, phoneDetails),
                  PairingProtocol.enroll(
                      DataInputStream(peer.inputStream),
                      DataOutputStream(peer.outputStream),
                      pin,
                      code,
                      clientKey,
                      details = companionDetails,
                  ),
              )
            }
        PairingProtocol.enrollmentTls()
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              (peer as SSLSocket).startHandshake()
              assertEquals(
                  PairingProtocol.Response(serverKey, 260),
                  PairingProtocol.enroll(
                      DataInputStream(peer.inputStream),
                      DataOutputStream(peer.outputStream),
                      PairingProtocol.certificatePin(
                          peer.session.peerCertificates[0] as X509Certificate,
                      ),
                      code,
                      clientKey,
                  ),
              )
            }
        PairingProtocol.enrollmentTls()
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              (peer as SSLSocket).startHandshake()
              assertEquals(
                  PairingProtocol.Response(serverKey, CompanionAddress.FIRST_SLOT),
                  PairingProtocol.enroll(
                      DataInputStream(peer.inputStream),
                      DataOutputStream(peer.outputStream),
                      pin,
                      code,
                      clientKey,
                      requestAssignedAddress = false,
                  ),
              )
            }
        PairingProtocol.pinnedTls(pin)
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              assertEquals(
                  serverKey,
                  PairingProtocol.probe(
                      DataInputStream(peer.inputStream), DataOutputStream(peer.outputStream), clientKey,
                  ),
              )
            }
        PairingProtocol.pinnedTls(pin)
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              assertEquals(
                  PairingProtocol.Response(serverKey, details = PairingProtocol.DeviceDetails("Test phone")),
                  PairingProtocol.exchangeDetails(
                      DataInputStream(peer.inputStream),
                      DataOutputStream(peer.outputStream),
                      clientKey,
                      "Test companion",
                  ),
              )
            }
        val wrongCode = (if (code.first() == '0') '1' else '0') + code.drop(1)
        PairingProtocol.enrollmentTls()
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 8000
              assertThrows(PairingProtocol.Rejected::class.java) {
                PairingProtocol.enroll(
                    DataInputStream(peer.inputStream),
                    DataOutputStream(peer.outputStream),
                    pin,
                    wrongCode,
                    clientKey,
                )
              }
            }
        val wrongPin = pin.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        PairingProtocol.pinnedTls(wrongPin)
            .socketFactory
            .createSocket(loopback, listener.localPort)
            .use { peer ->
              peer.soTimeout = 4000
              assertThrows(SSLException::class.java) { (peer as SSLSocket).startHandshake() }
            }
        serve.get(5, TimeUnit.SECONDS)
      }
    } finally {
      executor.shutdownNow()
    }
  }

  @Test
  fun detectsAnOlderHostBeforeSendingTheDeviceName() {
    val code = PairingProtocol.issuePin()
    val publicKey = Base64.getEncoder().encodeToString(ByteArray(32) { 17 })
    val output = ByteArrayOutputStream()

    assertThrows(PairingProtocol.EnrollmentDetailsUnsupported::class.java) {
      PairingProtocol.enroll(
          DataInputStream(ByteArrayInputStream(byteArrayOf())),
          DataOutputStream(output),
          ByteArray(16),
          code,
          publicKey,
          details = PairingProtocol.DeviceDetails("Test companion"),
      )
    }
    assertEquals(2, output.size())
  }

  private fun readRequest(
      input: DataInputStream,
      output: DataOutputStream,
      pin: ByteArray,
      claim: () -> String?,
  ) = runBlocking { PairingProtocol.readRequest(input, output, pin) { claim() } }

  private fun createIdentity(): KeyStore {
    val path = File(temp.root, "pairing-test.p12")
    val name =
        if (System.getProperty("os.name").orEmpty().startsWith("Windows")) "keytool.exe"
        else "keytool"
    val tool = File(System.getProperty("java.home"), "bin/$name")
    val process =
        ProcessBuilder(
                tool.absolutePath,
                "-genkeypair",
                "-keyalg",
                "EC",
                "-alias",
                "test",
                "-dname",
                "CN=Pairing Test",
                "-keystore",
                path.absolutePath,
                "-storetype",
                "PKCS12",
                "-storepass",
                PASSWORD,
                "-noprompt",
            )
            .redirectErrorStream(true)
            .start()
    val output = process.inputStream.bufferedReader().use { it.readText() }
    assertEquals(output, 0, process.waitFor())
    return KeyStore.getInstance("PKCS12").apply {
      path.inputStream().use { load(it, PASSWORD.toCharArray()) }
    }
  }

  private companion object {
    const val PASSWORD = "test-only"
  }
}
