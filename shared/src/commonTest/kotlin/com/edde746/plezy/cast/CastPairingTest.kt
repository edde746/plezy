package com.edde746.plezy.cast

import com.edde746.plezy.presentation.cast.CastDeviceKind
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest

class CastPairingTest {
    @Test
    fun `a device in the middle cant make the codes both devices show match`() = runTest {
        val (receiverEnd, toReceiver) = memoryConnection("10.0.0.66", "10.0.0.1")
        val (fromSender, senderEnd) = memoryConnection("10.0.0.2", "10.0.0.66")
        val receiverCode = CompletableDeferred<String>()
        val senderCodes = mutableListOf<String>()
        backgroundScope.launch {
            receiverHandshake(receiverEnd, TV, { null }, { _, code -> receiverCode.complete(code); false }, {}, backgroundScope)
        }
        val sender = async {
            runCatching { senderHandshake(senderEnd, PHONE, TV.id, { null }, true, { _, code -> senderCodes += code }, {}, {}, backgroundScope) }
        }

        // The receiver's hello goes on unchanged; the device in the middle pairs with the receiver as the phone.
        val hello = toReceiver.handshake() as Handshake.Hello
        fromSender.send(text(hello))
        val pair = fromSender.handshake() as Handshake.Pair
        val toReceiverKey = CastCrypto.pairingKey()
        val senderNonce = Base64.decode(pair.nonce)
        toReceiver.send(text(Handshake.Pair(PHONE, pair.nonce, Base64.encode(CastCrypto.commitment(senderNonce, toReceiverKey.publicKey)))))
        val receiverKey = Base64.decode((toReceiver.handshake() as Handshake.PairKey).key)
        toReceiver.send(text(Handshake.PairReveal(Base64.encode(toReceiverKey.publicKey))))
        val receiverNonce = Base64.decode(hello.nonce)
        val wanted = CastCrypto.pairing(toReceiverKey.agree(receiverKey), receiverNonce, senderNonce, toReceiverKey.publicKey, receiverKey, TV.id, PHONE.id).code
        assertEquals(wanted, receiverCode.await())

        // Towards the phone it has only the commitment when it must answer: the phone's key comes after its own.
        fromSender.send(text(Handshake.PairKey(Base64.encode(CastCrypto.pairingKey().publicKey))))
        val senderKey = Base64.decode((fromSender.handshake() as Handshake.PairReveal).key)
        assertTrue(CastCrypto.commitment(senderNonce, senderKey).contentEquals(Base64.decode(pair.commit)))
        // A key picked now, with the phone's in hand, comes too late: the phone has shown its code and takes no other.
        fromSender.send(text(Handshake.PairKey(Base64.encode(CastCrypto.pairingKey().publicKey))))

        assertTrue(sender.await().isFailure)
        assertEquals(1, senderCodes.size)
        // Left to chance, the codes match one time in a million.
        assertNotEquals(wanted, senderCodes.single())
    }

    @Test
    fun `a receiver ends a pairing whose key isnt the one the sender committed to`() = runTest {
        val (receiverEnd, toReceiver) = memoryConnection("10.0.0.66", "10.0.0.1")
        var asked = false
        val admission = async { receiverHandshake(receiverEnd, TV, { null }, { _, _ -> asked = true; true }, {}, backgroundScope) }

        toReceiver.handshake() as Handshake.Hello
        val nonce = CastCrypto.nonce()
        val committed = CastCrypto.pairingKey()
        toReceiver.send(text(Handshake.Pair(PHONE, Base64.encode(nonce), Base64.encode(CastCrypto.commitment(nonce, committed.publicKey)))))
        toReceiver.handshake() as Handshake.PairKey
        // Another key, picked after the receiver's came.
        toReceiver.send(text(Handshake.PairReveal(Base64.encode(CastCrypto.pairingKey().publicKey))))

        assertEquals(Admission.Rejected(true), admission.await())
        assertEquals(false, asked)
    }

    @Test
    fun `a sender tells a receiver of another protocol version from one it cant reach`() = runTest {
        val (fromSender, senderEnd) = memoryConnection("10.0.0.2", "10.0.0.1")
        fromSender.send(text(Handshake.Hello(CAST_PROTOCOL_VERSION - 1, TV, Base64.encode(CastCrypto.nonce()))))

        val failure = assertFailsWith<CastHandshakeException> {
            senderHandshake(senderEnd, PHONE, TV.id, { null }, true, { _, _ -> }, {}, {}, backgroundScope)
        }
        assertEquals(CastHandshakeException.Reason.INCOMPATIBLE, failure.reason)
    }

    private suspend fun FrameTransport.handshake(): Handshake =
        castJson.decodeFromString(Handshake.serializer(), (incoming.receive() as Frame.Text).readText())

    private fun text(message: Handshake): Frame = Frame.Text(castJson.encodeToString(Handshake.serializer(), message))

    private companion object {
        val TV = CastPeerInfo("tv-1", "Living Room", "tvOS", CastDeviceKind.TV)
        val PHONE = CastPeerInfo("phone-1", "Phone", "iOS", CastDeviceKind.HANDHELD)
    }
}
