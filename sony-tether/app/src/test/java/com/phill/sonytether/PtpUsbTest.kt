package com.phill.sonytether

import com.phill.sonytether.ptp.PtpException
import com.phill.sonytether.ptp.PtpUsb
import com.phill.sonytether.ptp.UsbPort
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** O que o log da A7R III mostrou: a câmera trava a porta logo depois da foto e responde atrasado. */
@RunWith(RobolectricTestRunner::class)
class PtpUsbTest {
    /** Cabo de mentira: cada leitura devolve o próximo pacote da fila, ou falha na hora (null = travada). */
    private class FakePort(vararg reads: ByteArray?) : UsbPort {
        val queue = ArrayDeque(reads.toList())
        val commands = ArrayList<Int>()
        var haltsCleared = 0
        /** Respostas do pedido de status (0x67), em ordem; vazio = não responde. */
        val statuses = ArrayDeque<Int>()
        var statusAsked = 0
        override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            if (queue.isEmpty()) return -1
            val next = queue.removeFirst() ?: return -1
            System.arraycopy(next, 0, buffer, offset, next.size)
            return next.size
        }
        override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
            if (length >= 8) commands += ByteBuffer.wrap(buffer, offset + 6, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            return length
        }
        override val outPacketSize = 512
        override val hasEvents = false
        override fun readEvent(buffer: ByteArray, timeoutMs: Int) = -1
        override fun clearHaltIn() = 0.also { haltsCleared++ }
        override fun clearHaltOut() = 0
        override fun classRequest(requestType: Int, request: Int, buffer: ByteArray?, length: Int): Int {
            if (request != 0x67 || buffer == null) return 0
            statusAsked++
            val code = statuses.removeFirstOrNull() ?: return 0
            ByteBuffer.wrap(buffer).order(ByteOrder.LITTLE_ENDIAN).putShort(4).putShort(code.toShort())
            return 4
        }
        override fun close() {}
    }

    private fun container(type: Int, code: Int, tid: Int, payload: ByteArray = ByteArray(0)): ByteArray =
        ByteBuffer.allocate(12 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(12 + payload.size).putShort(type.toShort()).putShort(code.toShort()).putInt(tid).put(payload).array()

    private val props = ByteArray(1833) { it.toByte() }

    @Test
    fun waitsForTheLateAnswerInsteadOfSendingAnotherCommand() {
        // Transação 1: a porta recusa duas vezes na hora e depois chegam os dados e a resposta.
        val port = FakePort(null, null, container(2, 0x9209, 1, props), container(3, 0x2001, 1))
        val ptp = PtpUsb(port)
        val r = ptp.transaction(0x9209)
        assertEquals(0x2001, r.code)
        assertArrayEquals(props, r.data)
        assertEquals(listOf(0x9209), port.commands) // um comando só: não mandou outro por cima
        assertEquals(2, port.haltsCleared)
    }

    @Test
    fun lateDataFromAnOlderTransactionIsDiscarded() {
        // Antes da resposta da transação 1 ainda chegam dados e resposta atrasados de uma anterior (0).
        val mine = byteArrayOf(9, 9, 9)
        val port = FakePort(
            container(2, 0x9209, 0, props), container(3, 0x2001, 0),
            container(2, 0x9209, 1, mine), container(3, 0x2001, 1),
        )
        val r = PtpUsb(port).transaction(0x9209)
        assertArrayEquals(mine, r.data)
    }

    @Test
    fun givesUpAfterManyStalls() {
        val port = FakePort(*arrayOfNulls<ByteArray>(100))
        val error = runCatching { PtpUsb(port).transaction(0x9209) }.exceptionOrNull()
        assertTrue(error is PtpException)
    }

    @Test
    fun recoverWaitsWhileTheCameraIsBusy() {
        // Log da A7R III: depois de uma queda a câmera responde "ocupada" (0x2019) por alguns segundos.
        val port = FakePort()
        port.statuses.addAll(listOf(0x2019, 0x2019, 0x2019, 0x2001))
        PtpUsb(port).recover()
        assertEquals(4, port.statusAsked) // esperou até ficar pronta, sem mandar comando nenhum
        assertTrue(port.commands.isEmpty())
    }

    @Test
    fun switchesToSmallReadsWhenThePhoneRefusesBigOnes() {
        // Galaxy com Android 17: leitura de 256 KB recusada na hora; de 16 KB, funciona.
        val answer = container(3, 0x2001, 1)
        var big = 0
        val port = object : UsbPort {
            override fun read(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int): Int {
                if (length > 16 * 1024) { big++; return -1 }
                System.arraycopy(answer, 0, buffer, offset, answer.size)
                return answer.size
            }
            override fun write(buffer: ByteArray, offset: Int, length: Int, timeoutMs: Int) = length
            override val outPacketSize = 512
            override val hasEvents = false
            override fun readEvent(buffer: ByteArray, timeoutMs: Int) = -1
            override fun clearHaltIn() = 0
            override fun clearHaltOut() = 0
            override fun classRequest(requestType: Int, request: Int, buffer: ByteArray?, length: Int) = 0
            override fun close() {}
        }
        val r = PtpUsb(port).transaction(0x1002, intArrayOf(1))
        assertEquals(0x2001, r.code)
        assertEquals(3, big)
    }
}
