package com.nuvio.build

import java.io.DataInputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildLogicBytecodeTest {
    @Test
    fun buildLogicRemainsLoadableOnJava17() {
        val bytecode = requireNotNull(javaClass.getResourceAsStream("KotlinStringLiteralKt.class"))
        DataInputStream(bytecode).use {
            it.readInt() // magic
            it.readUnsignedShort() // minor version
            assertEquals("Java 17 class file version", 61, it.readUnsignedShort())
        }
    }
}
