package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.knode.nulllogger.NullLogger
import java.lang.invoke.MethodHandle
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.Optional
import kotlin.coroutines.cancellation.CancellationException

/**
 * Reflection bridge over JDK 22+ `java.lang.foreign` (FFM) so JVM hosts compiled with
 * `jvmTarget = 11` can invoke native shared libraries, Win32 COM vtables, and macOS Objective-C
 * runtimes without CLI shell-outs or external JNI/JNA dependencies.
 */
internal class JvmTtsFfmHelper private constructor(
    private val linker: Any,
    val arenaClass: Class<*>,
    val segmentClass: Class<*>,
    private val lookupClass: Class<*>,
    private val fdClass: Class<*>,
    private val memLayoutClass: Class<*>,
    private val valueLayoutClass: Class<*>,
    private val linkerClass: Class<*>,
    private val optionClass: Class<*>
) {
    val autoArena: Any = arenaClass.getMethod("ofAuto").invoke(null)
    val nullSegment: Any = segmentClass.getField("NULL").get(null)

    val layoutByte: Any = valueLayoutClass.getField("JAVA_BYTE").get(null)
    val layoutShort: Any = valueLayoutClass.getField("JAVA_SHORT").get(null)
    val layoutInt: Any = valueLayoutClass.getField("JAVA_INT").get(null)
    val layoutLong: Any = valueLayoutClass.getField("JAVA_LONG").get(null)
    val layoutFloat: Any = valueLayoutClass.getField("JAVA_FLOAT").get(null)
    val layoutDouble: Any = valueLayoutClass.getField("JAVA_DOUBLE").get(null)
    val layoutAddress: Any = valueLayoutClass.getField("ADDRESS").get(null)
    val layoutBool: Any = valueLayoutClass.getField("JAVA_BOOLEAN").get(null)
    val addressByteSize: Long = memLayoutClass.getMethod("byteSize").invoke(layoutAddress) as Long

    private val ofSharedMethod: Method = arenaClass.getMethod("ofShared")
    private val arenaAllocateMethod: Method = arenaClass.getMethod(
        "allocate",
        Long::class.javaPrimitiveType,
        Long::class.javaPrimitiveType
    )
    private val arenaAllocateUtf8Method: Method = arenaClass.getMethod("allocateFrom", String::class.java)
    private val arenaAllocateCharsetMethod: Method = arenaClass.getMethod(
        "allocateFrom",
        String::class.java,
        Charset::class.java
    )
    private val arenaCloseMethod: Method = arenaClass.getMethod("close")

    private val libraryLookupMethod: Method = lookupClass.getMethod("libraryLookup", String::class.java, arenaClass)
    private val findMethod: Method = lookupClass.getMethod("find", String::class.java)

    private val fdOfMethod: Method
    private val fdOfVoidMethod: Method
    private val downcallBoundMethod: Method
    private val downcallUnboundMethod: Method
    private val upcallStubMethod: Method
    private val noOptions: Any

    private val segAddressMethod: Method = segmentClass.getMethod("address")
    private val segOfAddressMethod: Method = segmentClass.getMethod("ofAddress", Long::class.javaPrimitiveType)
    private val segReinterpretMethod: Method = segmentClass.getMethod("reinterpret", Long::class.javaPrimitiveType)
    private val segFillMethod: Method = segmentClass.getMethod("fill", Byte::class.javaPrimitiveType)
    private val segGetStringMethod: Method = segmentClass.getMethod("getString", Long::class.javaPrimitiveType)
    private val segGetStringCharsetMethod: Method = segmentClass.getMethod(
        "getString",
        Long::class.javaPrimitiveType,
        Charset::class.java
    )
    private val segGetByteMethod: Method = segmentClass.getMethod(
        "get",
        Class.forName("java.lang.foreign.ValueLayout\$OfByte"),
        Long::class.javaPrimitiveType
    )
    private val segSetByteMethod: Method = segmentClass.getMethod(
        "set",
        Class.forName("java.lang.foreign.ValueLayout\$OfByte"),
        Long::class.javaPrimitiveType,
        Byte::class.javaPrimitiveType
    )
    private val segGetIntMethod: Method = segmentClass.getMethod(
        "get",
        Class.forName("java.lang.foreign.ValueLayout\$OfInt"),
        Long::class.javaPrimitiveType
    )
    private val segSetIntMethod: Method = segmentClass.getMethod(
        "set",
        Class.forName("java.lang.foreign.ValueLayout\$OfInt"),
        Long::class.javaPrimitiveType,
        Int::class.javaPrimitiveType
    )
    private val segGetLongMethod: Method = segmentClass.getMethod(
        "get",
        Class.forName("java.lang.foreign.ValueLayout\$OfLong"),
        Long::class.javaPrimitiveType
    )
    private val segSetLongMethod: Method = segmentClass.getMethod(
        "set",
        Class.forName("java.lang.foreign.ValueLayout\$OfLong"),
        Long::class.javaPrimitiveType,
        Long::class.javaPrimitiveType
    )
    private val segGetShortMethod: Method = segmentClass.getMethod(
        "get",
        Class.forName("java.lang.foreign.ValueLayout\$OfShort"),
        Long::class.javaPrimitiveType
    )
    private val segSetShortMethod: Method = segmentClass.getMethod(
        "set",
        Class.forName("java.lang.foreign.ValueLayout\$OfShort"),
        Long::class.javaPrimitiveType,
        Short::class.javaPrimitiveType
    )
    private val segGetAddrMethod: Method = segmentClass.getMethod(
        "get",
        Class.forName("java.lang.foreign.AddressLayout"),
        Long::class.javaPrimitiveType
    )
    private val segSetAddrMethod: Method = segmentClass.getMethod(
        "set",
        Class.forName("java.lang.foreign.AddressLayout"),
        Long::class.javaPrimitiveType,
        segmentClass
    )

    init {
        val layoutArrayType = ReflectArray.newInstance(memLayoutClass, 0).javaClass
        val optionArrayType = ReflectArray.newInstance(optionClass, 0).javaClass
        fdOfMethod = fdClass.getMethod("of", memLayoutClass, layoutArrayType)
        fdOfVoidMethod = fdClass.getMethod("ofVoid", layoutArrayType)
        downcallBoundMethod = linkerClass.getMethod("downcallHandle", segmentClass, fdClass, optionArrayType)
        downcallUnboundMethod = linkerClass.getMethod("downcallHandle", fdClass, optionArrayType)
        upcallStubMethod = linkerClass.getMethod("upcallStub", MethodHandle::class.java, fdClass, arenaClass, optionArrayType)
        noOptions = ReflectArray.newInstance(optionClass, 0)
    }

    fun newSharedArena(): Any = ofSharedMethod.invoke(null)

    fun closeArena(arena: Any) {
        try {
            arenaCloseMethod.invoke(arena)
        } catch (e: InvocationTargetException) {
            rethrowFatal(e.cause)
            logger.warn("arena.close failed: ${e.cause?.message ?: e.message}")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn("arena.close failed: ${e.message}")
        }
    }

    fun allocate(arena: Any, byteSize: Long, alignment: Long = 8L): Any =
        arenaAllocateMethod.invoke(arena, byteSize, alignment)

    fun allocateUtf8(arena: Any, value: String): Any =
        arenaAllocateUtf8Method.invoke(arena, value)

    fun allocateUtf16(arena: Any, value: String): Any =
        arenaAllocateCharsetMethod.invoke(arena, "$value\u0000", StandardCharsets.UTF_16LE)

    fun loadLibraryOrNull(nameOrPath: String): Any? =
        try {
            libraryLookupMethod.invoke(null, nameOrPath, autoArena)
        } catch (e: InvocationTargetException) {
            rethrowFatal(e.cause)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    fun findSymbolOrNull(lookup: Any, name: String): Any? =
        try {
            @Suppress("UNCHECKED_CAST")
            val opt = findMethod.invoke(lookup, name) as Optional<Any>
            if (opt.isPresent) opt.get() else null
        } catch (e: InvocationTargetException) {
            rethrowFatal(e.cause)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    fun descriptor(retLayout: Any?, vararg argLayouts: Any): Any {
        val arr = ReflectArray.newInstance(memLayoutClass, argLayouts.size)
        for (i in argLayouts.indices) {
            ReflectArray.set(arr, i, argLayouts[i])
        }
        return if (retLayout == null) {
            fdOfVoidMethod.invoke(null, arr)
        } else {
            fdOfMethod.invoke(null, retLayout, arr)
        }
    }

    fun downcall(lookup: Any, name: String, retLayout: Any?, vararg argLayouts: Any): MethodHandle? {
        val sym = findSymbolOrNull(lookup, name) ?: return null
        val fd = descriptor(retLayout, *argLayouts)
        return downcallBoundMethod.invoke(linker, sym, fd, noOptions) as MethodHandle
    }

    fun downcallUnbound(retLayout: Any?, vararg argLayouts: Any): MethodHandle {
        val fd = descriptor(retLayout, *argLayouts)
        return downcallUnboundMethod.invoke(linker, fd, noOptions) as MethodHandle
    }

    fun upcallStub(target: MethodHandle, arena: Any, retLayout: Any?, vararg argLayouts: Any): Any {
        val fd = descriptor(retLayout, *argLayouts)
        return upcallStubMethod.invoke(linker, target, fd, arena, noOptions)
    }

    fun addressOf(segment: Any): Long = segAddressMethod.invoke(segment) as Long

    fun isNull(segment: Any?): Boolean = segment == null || addressOf(segment) == 0L

    fun segmentOfAddress(address: Long, size: Long): Any {
        val raw = segOfAddressMethod.invoke(null, address)
        return if (size > 0L) reinterpret(raw, size) else raw
    }

    fun reinterpret(segment: Any, byteSize: Long): Any =
        segReinterpretMethod.invoke(segment, byteSize)

    fun fillZero(segment: Any) {
        segFillMethod.invoke(segment, 0.toByte())
    }

    fun readUtf8(segment: Any?, maxBytes: Long = 4096L): String? {
        if (isNull(segment)) return null
        val bounded = reinterpret(segment!!, maxBytes)
        return segGetStringMethod.invoke(bounded, 0L) as String
    }

    fun readUtf16(segment: Any?, maxBytes: Long = 8192L): String? {
        if (isNull(segment)) return null
        val bounded = reinterpret(segment!!, maxBytes)
        return segGetStringCharsetMethod.invoke(bounded, 0L, StandardCharsets.UTF_16LE) as String
    }

    fun getByte(segment: Any, offset: Long = 0L): Byte = segGetByteMethod.invoke(segment, layoutByte, offset) as Byte
    fun setByte(segment: Any, offset: Long, value: Byte) { segSetByteMethod.invoke(segment, layoutByte, offset, value) }

    fun getShort(segment: Any, offset: Long = 0L): Short = segGetShortMethod.invoke(segment, layoutShort, offset) as Short
    fun setShort(segment: Any, offset: Long, value: Short) { segSetShortMethod.invoke(segment, layoutShort, offset, value) }

    fun getInt(segment: Any, offset: Long = 0L): Int = segGetIntMethod.invoke(segment, layoutInt, offset) as Int
    fun setInt(segment: Any, offset: Long, value: Int) { segSetIntMethod.invoke(segment, layoutInt, offset, value) }

    fun getLong(segment: Any, offset: Long = 0L): Long = segGetLongMethod.invoke(segment, layoutLong, offset) as Long
    fun setLong(segment: Any, offset: Long, value: Long) { segSetLongMethod.invoke(segment, layoutLong, offset, value) }

    fun getAddress(segment: Any, offset: Long = 0L): Any = segGetAddrMethod.invoke(segment, layoutAddress, offset)
    fun setAddress(segment: Any, offset: Long, value: Any) { segSetAddrMethod.invoke(segment, layoutAddress, offset, value) }

    fun allocatePointerCell(arena: Any): Any {
        val cell = allocate(arena, addressByteSize, addressByteSize)
        setAddress(cell, 0L, nullSegment)
        return cell
    }

    fun allocateIntCell(arena: Any, initial: Int = 0): Any {
        val cell = allocate(arena, 4L, 4L)
        setInt(cell, 0L, initial)
        return cell
    }

    companion object {
        private val logger = NullLogger("genericui:text2speech:ffm")

        @Volatile
        private var cachedChecked: Boolean = false

        @Volatile
        private var cachedHelper: JvmTtsFfmHelper? = null

        fun getOrNull(): JvmTtsFfmHelper? {
            if (cachedChecked) return cachedHelper
            synchronized(this) {
                if (cachedChecked) return cachedHelper
                val helper = tryCreateOrNull()
                cachedHelper = helper
                cachedChecked = true
                return helper
            }
        }

        private fun tryCreateOrNull(): JvmTtsFfmHelper? {
            val feature = try {
                Runtime.version().feature()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return null
            }
            if (feature < 22) return null

            return try {
                val linkerClass = Class.forName("java.lang.foreign.Linker")
                val optionClass = Class.forName("java.lang.foreign.Linker\$Option")
                val arenaClass = Class.forName("java.lang.foreign.Arena")
                val lookupClass = Class.forName("java.lang.foreign.SymbolLookup")
                val fdClass = Class.forName("java.lang.foreign.FunctionDescriptor")
                val memLayoutClass = Class.forName("java.lang.foreign.MemoryLayout")
                val valueLayoutClass = Class.forName("java.lang.foreign.ValueLayout")
                val segmentClass = Class.forName("java.lang.foreign.MemorySegment")
                val linker = linkerClass.getMethod("nativeLinker").invoke(null)
                JvmTtsFfmHelper(
                    linker = linker,
                    arenaClass = arenaClass,
                    segmentClass = segmentClass,
                    lookupClass = lookupClass,
                    fdClass = fdClass,
                    memLayoutClass = memLayoutClass,
                    valueLayoutClass = valueLayoutClass,
                    linkerClass = linkerClass,
                    optionClass = optionClass
                )
            } catch (e: InvocationTargetException) {
                rethrowFatal(e.cause)
                logger.debug("FFM initialization unavailable: ${e.cause?.message ?: e.message}")
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.debug("FFM initialization unavailable: ${e.message}")
                null
            }
        }

        fun rethrowFatal(cause: Throwable?) {
            if (cause is CancellationException) throw cause
            if (cause is Error) throw cause
        }
    }
}
