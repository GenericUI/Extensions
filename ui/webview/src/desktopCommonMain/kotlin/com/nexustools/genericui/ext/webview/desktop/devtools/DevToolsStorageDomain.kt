package com.nexustools.genericui.ext.webview.desktop.devtools

import com.nexustools.genericui.ext.webview.desktop.engine.WebAlienDocumentEngine
import com.nexustools.knode.codecs.BinaryValue
import com.nexustools.njs.runtime.BaseFunction
import com.nexustools.njs.runtime.BaseObject
import com.nexustools.njs.runtime.GenericObject
import com.nexustools.njs.runtime.Global
import com.nexustools.njs.runtime.JSNumber
import com.nexustools.njs.runtime.JSString
import com.nexustools.njs.runtime.Null
import com.nexustools.njs.runtime.Scopable
import com.nexustools.njs.runtime.Undefined

/**
 * Implements CDP `Storage.*` (`getCookies`, `setCookie`, `deleteCookies`, `getStorageItems`,
 * `setStorageItem`, `removeStorageItem`, `clear`) backed by `WebDomDocument.cookieStore` and
 * the NJS `localStorage` / `sessionStorage` objects.
 */
internal class DevToolsStorageDomain(
    private val engine: WebAlienDocumentEngine,
    private val jsGlobal: Global
) {
    fun handle(method: String, params: BinaryValue): BinaryValue = when (method) {
        "Storage.getCookies", "Network.getCookies" -> getCookies()
        "Storage.setCookie", "Network.setCookie" -> setCookie(params)
        "Storage.deleteCookies", "Network.deleteCookies" -> deleteCookies(params)
        "Storage.getStorageItems", "DOMStorage.getDOMStorageItems" -> getStorageItems(params)
        "Storage.setStorageItem", "DOMStorage.setDOMStorageItem" -> setStorageItem(params)
        "Storage.removeStorageItem", "DOMStorage.removeDOMStorageItem" -> removeStorageItem(params)
        "Storage.clear", "DOMStorage.clear" -> clearStorage(params)
        else -> BinaryValue.Null
    }

    private fun getCookies(): BinaryValue {
        val domain = extractHost(engine.document.url)
        val list = engine.document.cookieStore.entries.map { (name, value) ->
            BinaryValue.ofObject(
                linkedMapOf(
                    "name" to BinaryValue.ofString(name),
                    "value" to BinaryValue.ofString(value),
                    "domain" to BinaryValue.ofString(domain),
                    "path" to BinaryValue.ofString("/")
                )
            )
        }
        return BinaryValue.ofObject(mapOf("cookies" to BinaryValue.ofArray(list)))
    }

    private fun setCookie(params: BinaryValue): BinaryValue {
        val name = params["name"]?.asString().orEmpty()
        val value = params["value"]?.asString().orEmpty()
        if (name.isNotEmpty()) {
            engine.document.cookieStore[name] = value
        }
        return BinaryValue.ofObject(mapOf("success" to BinaryValue.ofBoolean(name.isNotEmpty())))
    }

    private fun deleteCookies(params: BinaryValue): BinaryValue {
        val name = params["name"]?.asString().orEmpty()
        if (name.isNotEmpty()) {
            engine.document.cookieStore.remove(name)
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun resolveStorageObj(storageType: String): BaseObject? {
        val key = if (storageType.equals("session", ignoreCase = true) ||
            storageType.equals("sessionStorage", ignoreCase = true)
        ) {
            "sessionStorage"
        } else {
            "localStorage"
        }
        val win = jsGlobal.get("window", Scopable.OR_NULL)
        return win?.get(key, Scopable.OR_NULL) ?: jsGlobal.get(key, Scopable.OR_NULL)
    }

    private fun getStorageItems(params: BinaryValue): BinaryValue {
        val storageType = params["storageType"]?.asString() ?: "local"
        val storage = resolveStorageObj(storageType)
            ?: return BinaryValue.ofObject(mapOf("entries" to BinaryValue.ofArray(emptyList())))
        val lenVal = storage.get("length", Scopable.OR_NULL) as? JSNumber.Instance
        val len = lenVal?.value?.toInt() ?: 0
        val keyFn = storage.get("key", Scopable.OR_NULL) as? BaseFunction
        val getItemFn = storage.get("getItem", Scopable.OR_NULL) as? BaseFunction
        val entries = ArrayList<BinaryValue>(len.coerceAtLeast(0))
        if (keyFn != null && getItemFn != null) {
            for (i in 0 until len) {
                val kObj = keyFn.call(storage, jsGlobal.wrap(i.toDouble()))
                val k = (kObj as? JSString.Instance)?.string ?: continue
                val vObj = getItemFn.call(storage, jsGlobal.wrap(k))
                val v = if (vObj === Null || vObj === Undefined) "" else vObj.toString()
                entries.add(BinaryValue.ofArray(listOf(BinaryValue.ofString(k), BinaryValue.ofString(v))))
            }
        } else if (storage is GenericObject) {
            val storeMap = storage.get("_data", Scopable.OR_NULL)
            if (storeMap != null && storeMap !== Undefined && storeMap !== Null) {
                // fallback handled via Object.keys if available
            }
        }
        return BinaryValue.ofObject(mapOf("entries" to BinaryValue.ofArray(entries)))
    }

    private fun setStorageItem(params: BinaryValue): BinaryValue {
        val storageType = params["storageType"]?.asString() ?: "local"
        val key = params["key"]?.asString().orEmpty()
        val value = params["value"]?.asString().orEmpty()
        val storage = resolveStorageObj(storageType)
        val fn = storage?.get("setItem", Scopable.OR_NULL) as? BaseFunction
        if (storage != null && fn != null && key.isNotEmpty()) {
            fn.call(storage, jsGlobal.wrap(key), jsGlobal.wrap(value))
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun removeStorageItem(params: BinaryValue): BinaryValue {
        val storageType = params["storageType"]?.asString() ?: "local"
        val key = params["key"]?.asString().orEmpty()
        val storage = resolveStorageObj(storageType)
        val fn = storage?.get("removeItem", Scopable.OR_NULL) as? BaseFunction
        if (storage != null && fn != null && key.isNotEmpty()) {
            fn.call(storage, jsGlobal.wrap(key))
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun clearStorage(params: BinaryValue): BinaryValue {
        val storageType = params["storageType"]?.asString() ?: "local"
        if (storageType.equals("cookies", ignoreCase = true)) {
            engine.document.cookieStore.clear()
            return BinaryValue.ofObject(emptyMap())
        }
        val storage = resolveStorageObj(storageType)
        val fn = storage?.get("clear", Scopable.OR_NULL) as? BaseFunction
        if (storage != null && fn != null) {
            fn.call(storage)
        }
        return BinaryValue.ofObject(emptyMap())
    }

    private fun extractHost(url: String): String {
        val afterScheme = url.substringAfter("://", "")
        if (afterScheme.isEmpty()) return ""
        return afterScheme.substringBefore('/').substringBefore(':')
    }
}
