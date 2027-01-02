package com.jimz011apps.hki7.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import java.net.URI

/** Key of the 3D home view in the page configs, and its route. */
const val HOUSE_3D_PAGE_KEY = "house3d"

/** What the 3D home view shows: a custom card script served by Home Assistant. */
fun house3dConfigOf(pageConfigs: Map<String, HKIPageConfig>): HKIHouse3dConfig =
    pageConfigs[HOUSE_3D_PAGE_KEY]?.house3dConfig ?: HKIHouse3dConfig()

/** `scheme://host[:port]` of [url], or null when it is not a web address. */
fun webOriginOf(url: String?): String? {
    val uri = runCatching { URI(url.orEmpty().trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()?.takeIf { it == "http" || it == "https" } ?: return null
    val host = uri.host?.takeIf(String::isNotBlank) ?: return null
    return "$scheme://$host" + if (uri.port >= 0) ":${uri.port}" else ""
}

/**
 * The address to load the script from. People know the file by where they put it, so the forms
 * that appear in Home Assistant's own instructions all work: `/local/home.js`, `local/home.js`,
 * `/config/www/home.js`, `www/home.js`, a bare `home.js`, and a full web address.
 */
fun house3dScriptUrl(origin: String, script: String): String? {
    val raw = script.trim().replace('\\', '/')
    if (raw.isEmpty()) return null
    if ("://" in raw) return raw.takeIf { webOriginOf(it) != null }
    // A scheme-relative address would quietly leave the Home Assistant server.
    if (raw.startsWith("//")) return null
    val path = raw.trimStart('/')
    val served = when {
        path.startsWith("config/www/") -> "local/" + path.removePrefix("config/www/")
        path.startsWith("www/") -> "local/" + path.removePrefix("www/")
        raw.startsWith("/") || path.startsWith("local/") || path.startsWith("hacsfiles/") -> path
        else -> "local/$path"
    }
    return "${origin.trimEnd('/')}/$served"
}

/** Home Assistant serves `/local` with a month-long cache, so an updated script needs a new address. */
internal fun withCacheKey(url: String, key: Long): String {
    val (base, fragment) = url.substringBefore('#') to url.substringAfter('#', "")
    val joined = base + (if ('?' in base) "&" else "?") + "hki7=" + key
    return if (fragment.isEmpty()) joined else "$joined#$fragment"
}

/** The card options as JSON: an empty object when blank, null when they are not a JSON object. */
fun house3dOptions(text: String): JsonObject? =
    if (text.isBlank()) JsonObject(emptyMap())
    else runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

private fun HAEntity.toHassState(): JsonObject = buildJsonObject {
    put("entity_id", JsonPrimitive(entity_id))
    put("state", JsonPrimitive(state))
    put("attributes", attributes ?: JsonObject(emptyMap()))
    last_changed?.let { put("last_changed", JsonPrimitive(it)) }
    last_updated?.let { put("last_updated", JsonPrimitive(it)) }
}

/**
 * The script that brings the page's `hass.states` from [previous] to [current]: everything the
 * first time ([previous] null), after that only what changed. Null when nothing did.
 */
internal fun house3dStatesScript(previous: Map<String, HAEntity>?, current: Map<String, HAEntity>): String? {
    val changed = current.filter { (id, entity) ->
        val before = previous?.get(id)
        before !== entity && before != entity
    }
    val removed = previous?.keys.orEmpty() - current.keys
    if (previous != null && changed.isEmpty() && removed.isEmpty()) return null
    val states = JsonObject(changed.mapValues { it.value.toHassState() })
    val gone = JsonArray(removed.map(::JsonPrimitive))
    return "window.__hki7.states(${previous == null},$states,$gone)"
}

/** A `hass.callService` request from the card. */
internal data class House3dServiceCall(val id: Int, val domain: String, val service: String, val data: JsonObject)

private val SERVICE_NAME = Regex("[a-z0-9_]+")

/** Domain and service become part of the request address, so anything but a plain name is refused. */
internal fun house3dServiceCall(message: JsonObject): House3dServiceCall? {
    fun text(key: String) = (message[key] as? JsonPrimitive)?.contentOrNull
    val id = text("id")?.toIntOrNull() ?: return null
    val domain = text("domain")?.takeIf(SERVICE_NAME::matches) ?: return null
    val service = text("service")?.takeIf(SERVICE_NAME::matches) ?: return null
    return House3dServiceCall(id, domain, service, message["data"] as? JsonObject ?: JsonObject(emptyMap()))
}

internal data class House3dPage(
    val origin: String,
    val scriptUrl: String,
    val element: String,
    val options: JsonObject,
    val language: String,
    val dark: Boolean,
    /** `#rrggbb` colours from the app theme. */
    val background: String,
    val surface: String,
    val text: String,
    val mutedText: String,
    val accent: String,
    /** Proves a bridge message came from this page's own script and not from a frame inside it. */
    val nonce: String,
)

/** The page that hosts the card: a small stand-in for the Home Assistant frontend around it. */
internal fun house3dHtml(page: House3dPage): String {
    val config = buildJsonObject {
        put("origin", JsonPrimitive(page.origin))
        put("script", JsonPrimitive(page.scriptUrl))
        put("element", JsonPrimitive(page.element.trim().removePrefix("custom:").lowercase()))
        put("options", page.options)
        put("language", JsonPrimitive(page.language))
        put("dark", JsonPrimitive(page.dark))
        put("nonce", JsonPrimitive(page.nonce))
    }
    // "<" never appears raw, so text in the options cannot end the script element.
    val json = config.toString().replace("<", "\\u003c")
    val css = "--primary-background-color:${page.background};--card-background-color:${page.surface};" +
        "--ha-card-background:${page.surface};--primary-text-color:${page.text};" +
        "--secondary-text-color:${page.mutedText};--primary-color:${page.accent};" +
        "background:${page.background};color:${page.text};color-scheme:${if (page.dark) "dark" else "light"}"
    return HOUSE_3D_TEMPLATE.replace("/*CSS*/", css).replace("\"CONFIG\"", json)
}

private const val HOUSE_3D_TEMPLATE = """<!DOCTYPE html>
<html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
:root{--header-height:0px;/*CSS*/}
html,body{margin:0;height:100%;overflow:hidden;overscroll-behavior:none;font-family:Roboto,sans-serif}
#host{position:fixed;top:0;left:0;width:100%;height:100%;overflow:auto}
#host>*{display:block;height:100%}
</style></head><body><div id="host"></div><script>
(() => {
  const cfg = "CONFIG", host = document.getElementById('host');
  const send = (type, data) => HKI7House3d.post(cfg.nonce, JSON.stringify(Object.assign({ type }, data)));
  const text = e => String((e && (e.message || (e.reason && e.reason.message))) || e || '');
  const own = [], define = customElements.define, calls = new Map();
  let el = null, states = null, dark = cfg.dark, next = 1, over = false, lastError = '', deadline = Infinity;

  /* Which elements the script brings along, for when no card name was filled in. */
  customElements.define = function (name, type, options) { own.push(name); return define.call(customElements, name, type, options); };
  /* A WebView can resolve 100% to nothing; the window's own height is always right. */
  const fit = () => { host.style.height = window.innerHeight + 'px'; };
  addEventListener('resize', fit); fit();

  const callService = (domain, service, data, target) => new Promise((resolve, reject) => {
    const id = next++; calls.set(id, { resolve, reject });
    send('service', { id, domain, service, data: Object.assign({}, data, target) });
  });
  const missing = name => () => Promise.reject(new Error('hass.' + name + ' is not available in HKI 7'));
  const hass = () => ({
    states, callService, connected: true, language: cfg.language, selectedLanguage: cfg.language,
    locale: { language: cfg.language }, themes: { darkMode: dark, themes: {} }, config: { state: 'RUNNING' }, user: {},
    hassUrl: (path = '') => new URL(path, cfg.origin).href,
    localize: key => key,
    formatEntityState: s => s.state + (s.attributes.unit_of_measurement ? ' ' + s.attributes.unit_of_measurement : ''),
    callWS: missing('callWS'), callApi: missing('callApi'),
  });
  const give = () => { if (el) el.hass = hass(); };
  const fail = (reason, detail) => { if (!over) { over = true; send('error', { reason, detail: detail || lastError }); } };

  const pick = () => {
    if (cfg.element) return customElements.get(cfg.element) ? cfg.element : null;
    const cards = (window.customCards || []).map(c => String(c.type).replace('custom:', ''));
    return cards.find(n => customElements.get(n)) || own[own.length - 1] || null;
  };
  const start = () => {
    if (over) return;
    const name = states && pick();
    if (!name) return Date.now() > deadline ? fail('element') : setTimeout(start, 50);
    over = true;
    try {
      const card = document.createElement(name);
      if (card.setConfig) card.setConfig(Object.assign({ type: 'custom:' + name, height: '100%' }, cfg.options));
      el = card; give(); host.append(card); send('shown');
    } catch (e) { over = false; fail('card', text(e)); }
  };

  addEventListener('error', e => { if (!over && e.message) { lastError = e.message; deadline = Math.min(deadline, Date.now() + 1000); } });
  addEventListener('hass-more-info', e => { const id = e.detail && e.detail.entityId; if (id) send('more-info', { entityId: id }); });
  addEventListener('hass-notification', e => { if (e.detail && e.detail.message) send('message', { message: String(e.detail.message) }); });

  window.__hki7 = {
    states(full, changed, removed) {
      states = full ? changed : Object.assign({}, states, changed);
      removed.forEach(id => delete states[id]);
      give();
    },
    result(id, error) {
      const call = calls.get(id); calls.delete(id);
      if (call) error === null ? call.resolve({}) : call.reject(new Error(error));
    },
  };

  const script = document.createElement('script');
  script.type = 'module'; script.src = cfg.script;
  script.onerror = () => fail('script');
  script.onload = () => { deadline = Math.min(deadline, Date.now() + 10000); start(); };
  document.head.append(script);
  send('ready');
})();
</script></body></html>"""
