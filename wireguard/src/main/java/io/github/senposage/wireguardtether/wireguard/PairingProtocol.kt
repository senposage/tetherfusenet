package io.github.senposage.wireguardtether.wireguard

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import org.bouncycastle.crypto.CryptoException
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload

object PairingProtocol {
  const val PAIRING_PORT = 51821
  const val MTU = 1280
  const val TIMEOUT_MS = 2500
  const val ENROLLMENT_TIMEOUT_MS = 8000
  const val PIN_LENGTH = 8
  private const val VERSION = 1
  private const val PROBE = 2
  private const val ENROLL = 3
  private const val ENROLL_WITH_ADDRESS = 4
  private const val PEER_DETAILS = 5
  private const val ENROLL_WITH_DETAILS = 6
  private const val DEVICE_NAME_LENGTH = 64
  private const val DEVICE_NAME_BYTES = DEVICE_NAME_LENGTH * 3
  private const val CERTIFICATE_PIN_SIZE = 16
  private const val KEY_SIZE = 32

  class Rejected :
      IOException("The pairing PIN is incorrect or expired. Generate a new PIN on the phone.")

  class EnrollmentDetailsUnsupported(cause: EOFException) :
      IOException("The phone does not accept device details during pairing", cause)

  sealed interface Request {
    val publicKey: String

    class Enroll(
        val pin: String,
        override val publicKey: String,
        val supportsAssignedAddress: Boolean,
        val details: DeviceDetails? = null,
    ) : Request

    class Probe(override val publicKey: String) : Request

    class Details(override val publicKey: String, val deviceName: String?) : Request
  }

  data class DeviceDetails(val name: String?)

  data class Response(
      val serverKey: String,
      val companionSlot: Int? = null,
      val details: DeviceDetails? = null,
  )

  fun issuePin(): String = SecureRandom().nextInt(100_000_000).toString().padStart(PIN_LENGTH, '0')

  fun isPin(value: String): Boolean = value.length == PIN_LENGTH && value.all { it in '0'..'9' }

  fun certificatePin(certificate: X509Certificate): ByteArray =
      MessageDigest.getInstance("SHA-256")
          .digest(certificate.publicKey.encoded)
          .copyOf(CERTIFICATE_PIN_SIZE)

  fun pinnedTls(expected: ByteArray): SSLContext {
    require(expected.size == CERTIFICATE_PIN_SIZE)
    return tls(expected)
  }

  // The J-PAKE exchange authenticates this certificate before the client saves it.
  fun enrollmentTls(): SSLContext = tls(null)

  private fun tls(expected: ByteArray?): SSLContext {
    val trust =
        object : X509TrustManager {
          override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

          override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            throw CertificateException("Client certificates are unsupported")
          }

          override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            val certificate =
                chain.firstOrNull() ?: throw CertificateException("Missing certificate")
            if (expected != null && !MessageDigest.isEqual(expected, certificatePin(certificate))) {
              throw CertificateException("Wi-Fi host does not match the paired phone")
            }
            certificate.checkValidity()
          }
        }
    return SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
  }

  suspend fun readRequest(
      input: DataInputStream,
      output: DataOutputStream,
      certificate: ByteArray,
      claimPin: suspend () -> String?,
  ): Request? {
    if (input.readUnsignedByte() != VERSION) throw IOException("Unsupported pairing version")
    return when (val command = input.readUnsignedByte()) {
      PROBE -> Request.Probe(readKey(input))
      PEER_DETAILS -> Request.Details(readKey(input), input.readDeviceName())
      ENROLL, ENROLL_WITH_ADDRESS, ENROLL_WITH_DETAILS -> {
        val pin = claimPin()
        output.writeBoolean(pin != null)
        output.flush()
        if (pin == null) return null
        authenticate(input, output, certificate, pin, phone = true)
        val key = readKey(input)
        val details = if (command == ENROLL_WITH_DETAILS) DeviceDetails(input.readDeviceName()) else null
        Request.Enroll(pin, key, command != ENROLL, details)
      }
      else -> throw IOException("Unsupported pairing request")
    }
  }

  fun enroll(
      input: DataInputStream,
      output: DataOutputStream,
      certificate: ByteArray,
      pin: String,
      publicKey: String,
      requestAssignedAddress: Boolean = true,
      details: DeviceDetails? = null,
  ): Response {
    require(isPin(pin))
    require(details == null || requestAssignedAddress)
    output.writeByte(VERSION)
    output.writeByte(
        when {
          details != null -> ENROLL_WITH_DETAILS
          requestAssignedAddress -> ENROLL_WITH_ADDRESS
          else -> ENROLL
        },
    )
    output.flush()
    val accepted =
        try {
          input.readBoolean()
        } catch (e: EOFException) {
          if (details != null) throw EnrollmentDetailsUnsupported(e)
          throw e
        }
    if (!accepted) throw Rejected()
    authenticate(input, output, certificate, pin, phone = false)
    output.write(keyBytes(publicKey))
    details?.let { output.writeDeviceName(it.name) }
    output.flush()
    val serverKey = readResponse(input) ?: throw Rejected()
    val slot = if (requestAssignedAddress) input.readUnsignedShort() else CompanionAddress.FIRST_SLOT
    if (!CompanionAddress.isValid(slot)) throw IOException("Invalid companion address assignment")
    return Response(serverKey, slot, if (details != null) DeviceDetails(input.readDeviceName()) else null)
  }

  fun probe(input: DataInputStream, output: DataOutputStream, publicKey: String): String? {
    output.writeByte(VERSION)
    output.writeByte(PROBE)
    output.write(keyBytes(publicKey))
    output.flush()
    return readResponse(input)
  }

  fun exchangeDetails(
      input: DataInputStream,
      output: DataOutputStream,
      publicKey: String,
      deviceName: String?,
  ): Response? {
    output.writeByte(VERSION)
    output.writeByte(PEER_DETAILS)
    output.write(keyBytes(publicKey))
    output.writeDeviceName(deviceName)
    output.flush()
    val key = readResponse(input) ?: return null
    return Response(key, details = DeviceDetails(input.readDeviceName()))
  }

  fun writeResponse(output: DataOutputStream, response: Response?) {
    output.writeBoolean(response != null)
    if (response != null) {
      output.write(keyBytes(response.serverKey))
      response.companionSlot?.let(output::writeShort)
      response.details?.let { output.writeDeviceName(it.name) }
    }
    output.flush()
  }

  private fun DataOutputStream.writeDeviceName(name: String?) {
    val encoded = name.displayName().orEmpty().encodeToByteArray()
    writeByte(encoded.size)
    write(encoded)
  }

  private fun DataInputStream.readDeviceName(): String? {
    val size = readUnsignedByte()
    if (size > DEVICE_NAME_BYTES) throw IOException("Invalid device name")
    return ByteArray(size).also(::readFully).decodeToString().displayName()
  }

  private fun String?.displayName(): String? =
      this?.filterNot(Char::isISOControl)?.trim()?.take(DEVICE_NAME_LENGTH)?.ifEmpty { null }

  private fun authenticate(
      input: DataInputStream,
      output: DataOutputStream,
      certificate: ByteArray,
      pin: String,
      phone: Boolean,
  ) {
    val identity = Base64.getEncoder().encodeToString(certificate)
    val phoneId = "TetherFuseNet phone $identity"
    val companionId = "TetherFuseNet companion $identity"
    val peer = if (phone) companionId else phoneId
    val participant =
        JPAKEParticipant(
            if (phone) phoneId else companionId,
            pin.toCharArray(),
            JPAKEPrimeOrderGroups.NIST_3072,
        )
    try {
      val first = participant.createRound1PayloadToSend()
      output.writeValues(
          first.gx1,
          first.gx2,
          *first.knowledgeProofForX1,
          *first.knowledgeProofForX2,
      )
      participant.validateRound1PayloadReceived(
          JPAKERound1Payload(
              peer,
              input.readValue(),
              input.readValue(),
              input.readProof(),
              input.readProof(),
          ),
      )

      val second = participant.createRound2PayloadToSend()
      output.writeValues(second.a, *second.knowledgeProofForX2s)
      participant.validateRound2PayloadReceived(
          JPAKERound2Payload(peer, input.readValue(), input.readProof()),
      )

      val shared = participant.calculateKeyingMaterial()
      val confirmation = participant.createRound3PayloadToSend(shared)
      output.writeValues(confirmation.macTag)
      participant.validateRound3PayloadReceived(JPAKERound3Payload(peer, input.readValue()), shared)
    } catch (_: CryptoException) {
      throw Rejected()
    }
  }

  private fun DataOutputStream.writeValues(vararg values: BigInteger) {
    for (value in values) {
      val encoded = value.toByteArray()
      writeShort(encoded.size)
      write(encoded)
    }
    flush()
  }

  private fun DataInputStream.readValue(): BigInteger {
    val size = readUnsignedShort()
    if (size !in 1..385) throw IOException("Invalid pairing packet")
    return BigInteger(ByteArray(size).also(::readFully))
  }

  private fun DataInputStream.readProof(): Array<BigInteger> = arrayOf(readValue(), readValue())

  private fun readResponse(input: DataInputStream): String? =
      if (input.readBoolean()) readKey(input) else null

  private fun readKey(input: DataInputStream): String =
      Base64.getEncoder().encodeToString(ByteArray(KEY_SIZE).also(input::readFully))

  private fun keyBytes(key: String): ByteArray =
      Base64.getDecoder().decode(key).also { require(it.size == KEY_SIZE) }
}
