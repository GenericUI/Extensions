@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.nexustools.genericui.ext.speech2text.windows

import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.UShortVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.set
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.posix.memset
import platform.windows.CREATE_NO_WINDOW
import platform.windows.CloseHandle
import platform.windows.CreatePipe
import platform.windows.CreateProcessW
import platform.windows.FILE_ATTRIBUTE_DIRECTORY
import platform.windows.GetExitCodeProcess
import platform.windows.GetFileAttributesW
import platform.windows.HANDLE
import platform.windows.HANDLEVar
import platform.windows.HANDLE_FLAG_INHERIT
import platform.windows.INVALID_FILE_ATTRIBUTES
import platform.windows.PROCESS_INFORMATION
import platform.windows.ReadFile
import platform.windows.SECURITY_ATTRIBUTES
import platform.windows.STARTF_USESTDHANDLES
import platform.windows.STARTUPINFOW
import platform.windows.SetHandleInformation
import platform.windows.TRUE
import platform.windows.TerminateProcess
import platform.windows.WAIT_OBJECT_0
import platform.windows.WAIT_TIMEOUT
import platform.windows.WaitForSingleObject
import platform.windows.WriteFile

/**
 * Minimal Win32 anonymous-pipe subprocess helper for `mingwMain` without event-loop dependencies.
 */
internal class WindowsPipedProcess(
    val processHandle: HANDLE,
    val stdinWrite: HANDLE,
    val stdoutRead: HANDLE
) {
    private var closed: Boolean = false
    private val readBuf = ByteArray(4096)
    private val pendingLine = StringBuilder()

    fun isAlive(): Boolean {
        if (closed) return false
        return WaitForSingleObject(processHandle, 0u) == WAIT_TIMEOUT.toUInt()
    }

    fun waitForExit(timeoutMs: UInt): Int? = memScoped {
        if (WaitForSingleObject(processHandle, timeoutMs) != WAIT_OBJECT_0.toUInt()) {
            return@memScoped null
        }
        val code = alloc<UIntVar>()
        if (GetExitCodeProcess(processHandle, code.ptr) != 0) code.value.toInt() else -1
    }

    fun writeLine(line: String): Boolean {
        if (closed) return false
        val bytes = (line + "\n").encodeToByteArray()
        return memScoped {
            val written = alloc<UIntVar>()
            bytes.usePinned { pinned ->
                WriteFile(stdinWrite, pinned.addressOf(0), bytes.size.toUInt(), written.ptr, null) != 0
            }
        }
    }

    fun readLine(): String? {
        while (true) {
            val nlIdx = pendingLine.indexOf('\n')
            if (nlIdx >= 0) {
                val out = pendingLine.substring(0, nlIdx).trimEnd('\r')
                pendingLine.deleteRange(0, nlIdx + 1)
                return out
            }
            if (closed) return null
            val nRead = memScoped {
                val readVar = alloc<UIntVar>()
                val ok = readBuf.usePinned { pinned ->
                    ReadFile(stdoutRead, pinned.addressOf(0), readBuf.size.toUInt(), readVar.ptr, null)
                }
                if (ok == 0) -1 else readVar.value.toInt()
            }
            if (nRead <= 0) {
                return if (pendingLine.isNotEmpty()) {
                    val tail = pendingLine.toString().trimEnd('\r')
                    pendingLine.clear()
                    tail
                } else {
                    null
                }
            }
            pendingLine.append(readBuf.decodeToString(0, nRead))
        }
    }

    fun destroyForcibly() {
        if (closed) return
        if (isAlive()) {
            TerminateProcess(processHandle, 1u)
            WaitForSingleObject(processHandle, 500u)
        }
        closeHandles()
    }

    fun closeHandles() {
        if (closed) return
        closed = true
        CloseHandle(stdinWrite)
        CloseHandle(stdoutRead)
        CloseHandle(processHandle)
    }

    companion object {
        fun fileExists(path: String): Boolean {
            val attrs = GetFileAttributesW(path)
            return attrs != INVALID_FILE_ATTRIBUTES && (attrs and FILE_ATTRIBUTE_DIRECTORY.toUInt()) == 0u
        }

        fun spawn(executable: String, args: List<String>): WindowsPipedProcess? = memScoped {
            val sa = alloc<SECURITY_ATTRIBUTES>()
            sa.nLength = sizeOf<SECURITY_ATTRIBUTES>().toUInt()
            sa.bInheritHandle = TRUE
            sa.lpSecurityDescriptor = null

            val stdinRead = alloc<HANDLEVar>()
            val stdinWrite = alloc<HANDLEVar>()
            val stdoutRead = alloc<HANDLEVar>()
            val stdoutWrite = alloc<HANDLEVar>()

            if (CreatePipe(stdinRead.ptr, stdinWrite.ptr, sa.ptr, 0u) == 0) return@memScoped null
            if (CreatePipe(stdoutRead.ptr, stdoutWrite.ptr, sa.ptr, 0u) == 0) {
                CloseHandle(stdinRead.value)
                CloseHandle(stdinWrite.value)
                return@memScoped null
            }

            SetHandleInformation(stdinWrite.value, HANDLE_FLAG_INHERIT.toUInt(), 0u)
            SetHandleInformation(stdoutRead.value, HANDLE_FLAG_INHERIT.toUInt(), 0u)

            val si = alloc<STARTUPINFOW>()
            memset(si.ptr, 0, sizeOf<STARTUPINFOW>().convert())
            si.cb = sizeOf<STARTUPINFOW>().toUInt()
            si.dwFlags = STARTF_USESTDHANDLES.toUInt()
            si.hStdInput = stdinRead.value
            si.hStdOutput = stdoutWrite.value
            si.hStdError = stdoutWrite.value

            val pi = alloc<PROCESS_INFORMATION>()
            memset(pi.ptr, 0, sizeOf<PROCESS_INFORMATION>().convert())

            val cmdLine = buildCommandLine(executable, args)
            val cmdBuf = allocArray<UShortVar>(cmdLine.length + 1)
            for (i in cmdLine.indices) {
                cmdBuf[i] = cmdLine[i].code.toUShort()
            }
            cmdBuf[cmdLine.length] = 0u

            val created = CreateProcessW(
                lpApplicationName = null,
                lpCommandLine = cmdBuf,
                lpProcessAttributes = null,
                lpThreadAttributes = null,
                bInheritHandles = TRUE,
                dwCreationFlags = CREATE_NO_WINDOW.toUInt(),
                lpEnvironment = null,
                lpCurrentDirectory = null,
                lpStartupInfo = si.ptr,
                lpProcessInformation = pi.ptr
            )

            CloseHandle(stdinRead.value)
            CloseHandle(stdoutWrite.value)

            if (created == 0) {
                CloseHandle(stdinWrite.value)
                CloseHandle(stdoutRead.value)
                return@memScoped null
            }

            pi.hThread?.let { CloseHandle(it) }
            val hProc = pi.hProcess
            val hIn = stdinWrite.value
            val hOut = stdoutRead.value
            if (hProc == null || hIn == null || hOut == null) {
                hIn?.let { CloseHandle(it) }
                hOut?.let { CloseHandle(it) }
                hProc?.let { CloseHandle(it) }
                return@memScoped null
            }
            WindowsPipedProcess(hProc, hIn, hOut)
        }

        private fun buildCommandLine(exe: String, args: List<String>): String {
            fun quote(arg: String): String {
                if (arg.isNotEmpty() && arg.none { it == ' ' || it == '\t' || it == '"' || it == '\n' }) {
                    return arg
                }
                val sb = StringBuilder("\"")
                var bs = 0
                for (ch in arg) {
                    when (ch) {
                        '\\' -> bs++
                        '"' -> {
                            repeat(bs * 2 + 1) { sb.append('\\') }
                            bs = 0
                            sb.append('"')
                        }
                        else -> {
                            repeat(bs) { sb.append('\\') }
                            bs = 0
                            sb.append(ch)
                        }
                    }
                }
                repeat(bs * 2) { sb.append('\\') }
                sb.append('"')
                return sb.toString()
            }
            return (listOf(exe) + args).joinToString(" ") { quote(it) }
        }
    }
}
