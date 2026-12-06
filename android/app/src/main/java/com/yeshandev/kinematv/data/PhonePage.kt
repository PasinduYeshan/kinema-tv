package com.yeshandev.kinematv.data

/** The phone page's HTML: the key cards, and the result after saving. Plain HTML, CSS and a few lines of script. */
internal object PhonePage {
    private const val EYE =
        """<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>"""
    private const val CHECK =
        """<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M20 6 9 17l-5-5"/></svg>"""
    private const val ALERT =
        """<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9"/><path d="M12 8v5M12 16h.01"/></svg>"""

    private val head = """<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="no-referrer"><title>Kinema keys</title><style>
:root{color-scheme:light dark;--bg:#f4f5f7;--card:#fff;--text:#16171b;--muted:#5e616b;--line:#c9ccd4;--soft:#e2e4e9;--accent:#8a5a00;--onaccent:#fff;--pick:#fff4df;--ok:#1d7a3e;--bad:#b42318}
@media (prefers-color-scheme:dark){:root{--bg:#0e0f13;--card:#1a1c22;--text:#edeef2;--muted:#a9adb8;--line:#3a3e49;--soft:#2c2f38;--accent:#e8b04a;--onaccent:#1b1405;--pick:#3a2f18;--ok:#5fd08a;--bad:#ff8a80}}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:16px/1.5 system-ui,-apple-system,sans-serif}
main{max-width:520px;margin:0 auto;padding:24px 16px 32px;display:flex;flex-direction:column;gap:16px}
a{color:var(--accent)}.brand{font-weight:700;font-size:15px;color:var(--accent)}
h1{margin:0;font-size:28px;line-height:1.15}p{margin:0}.muted{color:var(--muted)}
.card{background:var(--card);border:1px solid var(--soft);border-radius:16px;padding:16px;display:flex;flex-direction:column;gap:12px}
.card.set{border:2px solid var(--ok)}
.top{display:flex;justify-content:space-between;align-items:center;gap:8px}h2{margin:0;font-size:17px}
.badge{display:inline-flex;align-items:center;gap:6px;font-size:13px;font-weight:600;color:var(--ok)}
.opt{font-size:13px;font-weight:600;color:var(--muted);border:1px solid var(--line);border-radius:12px;padding:2px 10px}
.pick{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.pick label{display:flex;align-items:center;justify-content:center;gap:8px;min-height:44px;border:1px solid var(--line);border-radius:10px}
.pick label:has(input:checked){border:2px solid var(--accent);background:var(--pick);font-weight:600}
.key{display:flex;gap:8px}
.key input{flex:1;min-width:0;font:inherit;padding:12px 14px;border:1px solid var(--line);border-radius:10px;background:var(--card);color:var(--text)}
input:focus-visible,button:focus-visible,summary:focus-visible{outline:3px solid var(--accent);outline-offset:2px}
.eye{flex:none;width:46px;height:46px;border:1px solid var(--line);border-radius:10px;background:var(--bg);color:var(--muted);display:flex;align-items:center;justify-content:center;cursor:pointer}
.eye[aria-pressed=true]{color:var(--accent);border-color:var(--accent)}
ol{margin:0;padding-left:20px;font-size:14px;color:var(--muted)}
details summary{min-height:44px;display:flex;align-items:center;font-weight:600;color:var(--accent);cursor:pointer;list-style:none}
details summary::-webkit-details-marker{display:none}
details[open] summary{display:none}.stack{display:flex;flex-direction:column;gap:8px}
label.lbl{font-size:14px;font-weight:600}
.save{min-height:52px;border:0;border-radius:12px;background:var(--accent);color:var(--onaccent);font:600 17px system-ui,sans-serif;cursor:pointer}
.ghost{min-height:52px;border:1px solid var(--line);border-radius:12px;background:var(--card);color:var(--text);font-weight:600;display:flex;align-items:center;justify-content:center;text-decoration:none}
.notice{padding:12px 14px;border-radius:12px;border:1px solid var(--bad);color:var(--bad);background:var(--card)}
.row{display:grid;grid-template-columns:22px minmax(0,1fr) auto;align-items:center;gap:12px;padding:14px 0;border-top:1px solid var(--soft)}
.row:first-child{border-top:0}.ok{color:var(--ok)}.bad{color:var(--bad)}
.hero{display:flex;flex-direction:column;align-items:center;gap:12px;text-align:center;padding:8px 0}
.circle{width:64px;height:64px;border-radius:32px;display:flex;align-items:center;justify-content:center}
.circle svg{width:32px;height:32px}
</style></head><body><main><span class="brand">Kinema</span>"""

    private const val SCRIPT = """<script>
document.querySelectorAll('.eye').forEach(function(b){b.addEventListener('click',function(){var i=document.getElementById(b.getAttribute('data-for'));var show=i.type==='password';i.type=show?'text':'password';b.setAttribute('aria-pressed',show);b.setAttribute('aria-label',show?'Hide key':'Show key')})});
function pickService(){var s=document.querySelector('input[name=service]:checked').value;document.querySelectorAll('[data-service]').forEach(function(e){e.hidden=e.getAttribute('data-service')!==s});var saved=document.getElementById('saved-service');document.getElementById('debrid_key').placeholder=saved&&saved.textContent===s?'Paste to replace':'Paste your key here'}
document.querySelectorAll('input[name=service]').forEach(function(r){r.addEventListener('change',pickService)});pickService();
</script>"""

    fun form(statuses: List<KeyStatus>, service: DebridService, notice: String? = null): String = buildString {
        val by = statuses.associateBy { it.group }
        val set = statuses.count { it.isSet }
        append(head)
        append("<h1>Keys for your TV</h1>")
        append("<p class=\"muted\">$set of ${KeyGroup.entries.size} set on the TV. Only the debrid key is needed to play. Keys go straight to the TV on your home network.</p>")
        if (notice != null) append("<div class=\"notice\" role=\"alert\">").append(escape(notice)).append("</div>")
        append("<form method=\"post\" autocomplete=\"off\" class=\"stack\" style=\"gap:12px\">")

        // Debrid: required, with the service picked here.
        val debrid = by[KeyGroup.Debrid]
        card(KeyGroup.Debrid, debrid, badge = debrid?.takeIf { it.isSet }?.let { "${service.label} saved" }) {
            append("<fieldset style=\"border:0;margin:0;padding:0\"><legend class=\"muted\" style=\"padding:0;margin-bottom:8px;font-size:14px\">Service</legend><div class=\"pick\">")
            for (s in DebridService.entries) {
                append("<label><input type=\"radio\" name=\"service\" value=\"").append(s.name).append("\"")
                if (s == service) append(" checked")
                append(">").append(s.label).append("</label>")
            }
            append("</div></fieldset>")
            keyInput("debrid_key", "Debrid API key", if (debrid?.isSet == true) "Paste to replace" else "Paste your key here")
            // The key saved is for the TV's current service; picking the other one asks for a new key.
            if (debrid?.isSet == true) append("<span hidden id=\"saved-service\">").append(service.name).append("</span>")
            append("<ol data-service=\"RealDebrid\"><li>Open <a href=\"https://real-debrid.com/apitoken\">real-debrid.com/apitoken</a> and sign in</li><li>Copy your API token</li></ol>")
            append("<ol data-service=\"AllDebrid\"><li>Open <a href=\"https://alldebrid.com/apikeys\">alldebrid.com/apikeys</a> and sign in</li><li>Create a key and copy it</li></ol>")
        }

        val tmdb = by[KeyGroup.Tmdb]
        card(KeyGroup.Tmdb, tmdb, badge = tmdb?.takeIf { it.isSet }?.let { "Saved" }) {
            keyInput("tmdb", "TMDB API Read Access Token", if (tmdb?.isSet == true) "Paste to replace" else "Paste your token here")
            append("<ol><li>Open <a href=\"https://www.themoviedb.org/settings/api\">themoviedb.org/settings/api</a></li><li>Copy the <b>API Read Access Token</b> (the long one)</li></ol>")
        }

        val subs = by[KeyGroup.OpenSubtitles]
        card(KeyGroup.OpenSubtitles, subs, badge = subs?.takeIf { it.isSet }?.let { "Saved" }) {
            keyInput("opensubtitles_key", "OpenSubtitles API key", if (subs?.isSet == true) "Paste to replace" else "Paste your key here")
            append("<ol><li>In your opensubtitles.com profile, open API consumers</li><li>Create a consumer and copy its key</li></ol>")
            append("<details><summary>+ Add username and password</summary><div class=\"stack\">")
            append("<p class=\"muted\" style=\"font-size:14px\">Only needed to download more than a few subtitles a day.</p>")
            append("<label class=\"lbl\" for=\"opensubtitles_user\">Username</label><div class=\"key\"><input id=\"opensubtitles_user\" name=\"opensubtitles_user\" type=\"text\" autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\"></div>")
            append("<label class=\"lbl\" for=\"opensubtitles_password\">Password</label>")
            keyInput("opensubtitles_password", "OpenSubtitles password", "")
            append("</div></details>")
        }

        val trakt = by[KeyGroup.Trakt]
        card(KeyGroup.Trakt, trakt, badge = trakt?.takeIf { it.isSet }?.let { "Saved" }) {
            keyInput("trakt_client_id", "Trakt Client ID", if (trakt?.isSet == true) "Paste to replace" else "Paste the Client ID here")
            append("<ol><li>Open <a href=\"https://app.trakt.tv/settings/apps\">app.trakt.tv/settings/apps</a> and create an app (any redirect URI works)</li><li>Copy its <b>Client ID</b></li><li>Then sign in on the TV in Settings › Trakt</li></ol>")
        }

        append("<button type=\"submit\" class=\"save\" style=\"margin-top:4px\">Save to TV</button>")
        append("<p class=\"muted\" style=\"text-align:center;font-size:14px\">Empty fields keep what the TV already has.</p>")
        append("</form>").append(SCRIPT).append("</main></body></html>")
    }

    fun done(statuses: List<KeyStatus>): String = buildString {
        val failed = statuses.count { it.state == KeyState.Failed }
        append(head)
        append("<div class=\"hero\" role=\"status\">")
        if (failed == 0) {
            append("<span class=\"circle ok\" style=\"background:color-mix(in srgb,var(--ok) 18%,transparent)\">$CHECK</span>")
            append("<h1>Saved on your TV</h1><p class=\"muted\">Kinema checked each key. You can put your phone away.</p>")
        } else {
            append("<span class=\"circle bad\" style=\"background:color-mix(in srgb,var(--bad) 16%,transparent)\">$ALERT</span>")
            append("<h1>Saved, but ${if (failed == 1) "a key" else "$failed keys"} didn't work</h1><p class=\"muted\">Check the key below and paste it again.</p>")
        }
        append("</div><section class=\"card\" aria-label=\"Keys on the TV\" style=\"padding:4px 16px;gap:0\">")
        for (s in statuses) {
            append("<div class=\"row\">")
            when (s.state) {
                KeyState.Connected -> append("<span class=\"ok\">$CHECK</span>")
                KeyState.Failed -> append("<span class=\"bad\">$ALERT</span>")
                else -> append("<span></span>")
            }
            append("<span style=\"display:flex;flex-direction:column;min-width:0\"><b style=\"font-weight:600\">").append(escape(s.label)).append("</b>")
            if (s.state == KeyState.Failed && s.detail != null) append("<span class=\"bad\" style=\"font-size:14px\">").append(escape(s.detail)).append("</span>")
            append("</span>")
            when (s.state) {
                KeyState.Connected -> append("<span class=\"ok\" style=\"font-size:14px;font-weight:600\">Connected</span>")
                KeyState.Failed -> append("<a href=\"\" style=\"font-size:14px;font-weight:600;min-height:44px;display:flex;align-items:center\">Fix</a>")
                KeyState.NotSet -> append("<span class=\"muted\" style=\"font-size:14px\">${if (s.group.required) "Not set" else "Optional, not set"}</span>")
                else -> append("<span class=\"muted\" style=\"font-size:14px\">Saved</span>")
            }
            append("</div>")
        }
        append("</section><a class=\"ghost\" href=\"\" style=\"margin-top:8px\">Change a key</a></main></body></html>")
    }

    private fun StringBuilder.card(group: KeyGroup, status: KeyStatus?, badge: String?, body: StringBuilder.() -> Unit) {
        val id = "c-${group.name}"
        append("<section class=\"card").append(if (status?.isSet == true) " set" else "").append("\" aria-labelledby=\"$id\">")
        append("<div class=\"top\"><h2 id=\"$id\">").append(escape(group.title)).append("</h2>")
        when {
            badge != null -> append("<span class=\"badge\">$CHECK").append(escape(badge)).append("</span>")
            !group.required -> append("<span class=\"opt\">Optional</span>")
        }
        append("</div><p class=\"muted\" style=\"font-size:14px\">")
        append(if (group.required) "Required. " else "").append(escape(group.purpose)).append(".</p>")
        body()
        append("</section>")
    }

    private fun StringBuilder.keyInput(name: String, label: String, placeholder: String) {
        append("<div class=\"key\"><input id=\"$name\" name=\"$name\" type=\"password\" aria-label=\"").append(escape(label))
            .append("\" placeholder=\"").append(escape(placeholder))
            .append("\" autocapitalize=\"off\" autocorrect=\"off\" spellcheck=\"false\">")
        append("<button type=\"button\" class=\"eye\" data-for=\"$name\" aria-label=\"Show key\" aria-pressed=\"false\">$EYE</button></div>")
    }

    fun escape(text: String) =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
