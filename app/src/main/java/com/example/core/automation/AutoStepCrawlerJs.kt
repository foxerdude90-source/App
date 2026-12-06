package com.example.core.automation

/**
 * Generates self-contained, zero-dependency JavaScript snippets injected into Android's
 * live Chromium `WebView` for the Auto-Step Page Automation Crawler.
 *
 * Security notes:
 *  - Zero `@JavascriptInterface` exposure required; all observations return via
 *    `evaluateJavascript` string callbacks.
 *  - Dynamic parameters passed into JS are strictly typed primitives (`Int`, `Boolean`),
 *    preventing script-injection vulnerabilities.
 */
object AutoStepCrawlerJs {

    fun buildBootstrapHooksJs(turboTimerBoost: Boolean): String {
        val turboFlag = if (turboTimerBoost) "true" else "false"
        return """
            (function() {
              if (!window.__clipperAutoState) {
                window.__clipperAutoState = { xhrUrls: [], popupsBlocked: 0, hooked: false, turbo: false };
              }
              var st = window.__clipperAutoState;
              st.turbo = $turboFlag;
              if (st.hooked) return;
              st.hooked = true;

              // Block pop-under and spam ad tabs cleanly
              try {
                window.open = function() {
                  st.popupsBlocked += 1;
                  return null;
                };
              } catch (e) {}

              var urlRx = /https?:\/\/[^\s"'<>\\]+/g;
              function recordTextUrls(txt) {
                if (!txt || typeof txt !== 'string') return;
                var m = txt.match(urlRx);
                if (!m) return;
                for (var i = 0; i < Math.min(m.length, 10); i++) {
                  var u = m[i].replace(/\\\//g, '/').replace(/["'\]\},;]+$/, '');
                  if (st.xhrUrls.indexOf(u) === -1 && st.xhrUrls.length < 40) {
                    st.xhrUrls.push(u);
                  }
                }
              }

              // Hook fetch() responses for JSON-delivered destination URLs
              try {
                var origFetch = window.fetch;
                if (origFetch) {
                  window.fetch = function() {
                    return origFetch.apply(this, arguments).then(function(resp) {
                      try {
                        var ct = (resp.headers && resp.headers.get('content-type')) || '';
                        if (ct.indexOf('json') !== -1 || ct.indexOf('text') !== -1) {
                          resp.clone().text().then(recordTextUrls).catch(function(){});
                        }
                      } catch (e) {}
                      return resp;
                    });
                  };
                }
              } catch (e) {}

              // Hook XMLHttpRequest responses
              try {
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function() {
                  this.addEventListener('load', function() {
                    try {
                      if (this.responseText) recordTextUrls(this.responseText.slice(0, 12000));
                    } catch (e) {}
                  });
                  return origSend.apply(this, arguments);
                };
              } catch (e) {}

              // Optional client-side timer accelerator (only active when user enables Turbo mode)
              try {
                var origSetTimeout = window.setTimeout;
                var origSetInterval = window.setInterval;
                window.setTimeout = function(fn, delay) {
                  var d = Number(delay) || 0;
                  if (st.turbo && d >= 900 && d <= 60000) {
                    arguments[1] = Math.max(120, Math.floor(d / 5));
                  }
                  return origSetTimeout.apply(this, arguments);
                };
                window.setInterval = function(fn, delay) {
                  var d = Number(delay) || 0;
                  if (st.turbo && d >= 900 && d <= 15000) {
                    arguments[1] = Math.max(180, Math.floor(d / 5));
                  }
                  return origSetInterval.apply(this, arguments);
                };
              } catch (e) {}
            })();
        """.trimIndent()
    }

    fun buildObserveAndCleanJs(removeAdOverlays: Boolean): String {
        val cleanFlag = if (removeAdOverlays) "true" else "false"
        return """
            (function() {
              try {
                var vw = window.innerWidth || document.documentElement.clientWidth || 390;
                var vh = window.innerHeight || document.documentElement.clientHeight || 844;
                var curHost = (window.location.hostname || '').toLowerCase();
                var overlaysRemoved = 0;

                // 1. Remove full-screen clickjack ad overlays & modal ad backdrops safely
                if ($cleanFlag) {
                  var fixedEls = document.querySelectorAll('div, section, aside, ins, iframe');
                  for (var i = 0; i < Math.min(fixedEls.length, 260); i++) {
                    var el = fixedEls[i];
                    if (!el || !el.getBoundingClientRect) continue;
                    var cs = window.getComputedStyle(el);
                    if (!cs || cs.display === 'none' || cs.visibility === 'hidden') continue;
                    var pos = cs.position;
                    var z = parseInt(cs.zIndex, 10) || 0;
                    var rect = el.getBoundingClientRect();
                    var areaRatio = (rect.width * rect.height) / Math.max(1, vw * vh);
                    var clsId = ((el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '')).toLowerCase();
                    var isAdTag = el.tagName === 'INS' || clsId.indexOf('adsbygoogle') !== -1 || clsId.indexOf('popunder') !== -1 || clsId.indexOf('ad-overlay') !== -1;
                    var hasCaptcha = !!el.querySelector && !!el.querySelector('iframe[src*="recaptcha"], iframe[src*="hcaptcha"], iframe[src*="turnstile"], .g-recaptcha, .h-captcha, .cf-turnstile');
                    var hasForm = !!el.querySelector && !!el.querySelector('form, input[type="submit"], button');
                    if (isAdTag && !hasCaptcha) {
                      el.style.setProperty('display', 'none', 'important');
                      overlaysRemoved++;
                    } else if ((pos === 'fixed' || pos === 'absolute') && z >= 999 && areaRatio > 0.45 && !hasCaptcha && !hasForm) {
                      el.style.setProperty('display', 'none', 'important');
                      el.style.setProperty('pointer-events', 'none', 'important');
                      overlaysRemoved++;
                    }
                  }
                  if (document.body && window.getComputedStyle(document.body).overflow === 'hidden') {
                    document.body.style.overflow = 'auto';
                  }
                }

                // 2. Detect CAPTCHA widgets
                var captcha = false;
                var captchaProvider = '';
                var recaptcha = document.querySelector('iframe[src*="recaptcha/api2/anchor"], iframe[src*="recaptcha/enterprise"], .g-recaptcha');
                var hcaptcha = document.querySelector('iframe[src*="hcaptcha.com"], .h-captcha');
                var turnstile = document.querySelector('iframe[src*="challenges.cloudflare.com"], .cf-turnstile');
                if (recaptcha && recaptcha.getBoundingClientRect().height > 20) {
                  captcha = true; captchaProvider = 'reCAPTCHA';
                } else if (hcaptcha && hcaptcha.getBoundingClientRect().height > 20) {
                  captcha = true; captchaProvider = 'hCaptcha';
                } else if (turnstile && turnstile.getBoundingClientRect().height > 20) {
                  captcha = true; captchaProvider = 'Cloudflare Turnstile';
                }

                // 3. Extract visible page text for countdown timers & step badges
                var bodyText = (document.body && document.body.innerText ? document.body.innerText : '').replace(/\s+/g, ' ').trim();
                var bodySample = bodyText.slice(0, 900);
                var stepBadge = '';
                var stepMatch = bodyText.match(/(?:step|stage|page)\s*\d+\s*(?:of|\/)\s*\d+/i);
                if (stepMatch) stepBadge = stepMatch[0].trim();

                var countdown = -1;
                var cdPatterns = [
                  /(?:please\s+wait|wait|redirecting\s+in|link\s+(?:ready|will\s+appear)\s+in|unlocking\s+in|seconds?\s+remaining|remaining)\D{0,18}(\d{1,2})\s*(?:s|sec|second|seconds)?/i,
                  /(\d{1,2})\s*(?:seconds?|secs?)\s*(?:left|remaining|to\s+continue|before)/i
                ];
                for (var p = 0; p < cdPatterns.length; p++) {
                  var cm = bodySample.match(cdPatterns[p]);
                  if (cm && cm[1]) {
                    var secs = parseInt(cm[1], 10);
                    if (secs > 0 && secs <= 60) {
                      countdown = secs;
                      break;
                    }
                  }
                }
                if (countdown === -1) {
                  var timerNodes = document.querySelectorAll('[id*="timer"], [id*="countdown"], [class*="timer"], [class*="countdown"], [id*="seconds"]');
                  for (var t = 0; t < Math.min(timerNodes.length, 12); t++) {
                    var tn = timerNodes[t];
                    var tr = tn.getBoundingClientRect();
                    if (tr.width <= 0 || tr.height <= 0) continue;
                    var tt = (tn.innerText || '').trim();
                    var tm = tt.match(/^(\d{1,2})(?:\s*s|\s*sec|\s*seconds)?$/i);
                    if (tm) {
                      var sv = parseInt(tm[1], 10);
                      if (sv > 0 && sv <= 60) { countdown = sv; break; }
                    }
                  }
                }

                // 4. Scan clickable progression / download candidates (standard controls + cursor:pointer div/span/label buttons)
                var candidates = [];
                var downloads = [];
                var seenEls = [];
                var dlExtRx = /\.(mp4|mkv|webm|mp3|flac|wav|zip|rar|7z|apk|xapk|pdf|epub|cbz|cbr|glb|obj|fbx|stl|exe|dmg|iso|lua|txt)(\?|$)/i;
                var btnClsRx = /(btn|button|cta|continue|verify|next|unlock|get-link|getlink|download|skip|step|proceed|submit)/i;
                var primaryNodes = document.querySelectorAll('a, button, input[type="submit"], input[type="button"], input[type="checkbox"], [role="button"], [onclick]');
                var extraNodes = document.querySelectorAll('div, span, label, p, li, h3, h4');
                var allNodes = [];
                for (var pi = 0; pi < Math.min(primaryNodes.length, 140); pi++) allNodes.push({ el: primaryNodes[pi], primary: true });
                for (var ei = 0; ei < Math.min(extraNodes.length, 260); ei++) {
                  var eel = extraNodes[ei];
                  if (!eel || !eel.getBoundingClientRect) continue;
                  var ecs = window.getComputedStyle(eel);
                  if (!ecs || ecs.display === 'none' || ecs.visibility === 'hidden') continue;
                  var clsText = ((eel.id || '') + ' ' + (typeof eel.className === 'string' ? eel.className : ''));
                  var isPointer = ecs.cursor === 'pointer' || btnClsRx.test(clsText);
                  if (!isPointer) continue;
                  var er = eel.getBoundingClientRect();
                  if (er.width < 28 || er.height < 18 || er.height > 150 || er.width > vw * 0.98) continue;
                  var etxt = (eel.innerText || '').replace(/\s+/g, ' ').trim();
                  if (etxt.length >= 2 && etxt.length <= 75) {
                    allNodes.push({ el: eel, primary: false });
                  }
                }
                var candIdx = 0;
                for (var n = 0; n < Math.min(allNodes.length, 220); n++) {
                  var entry = allNodes[n];
                  var el = entry.el;
                  if (!el || !el.getBoundingClientRect || seenEls.indexOf(el) !== -1) continue;
                  seenEls.push(el);
                  var rect = el.getBoundingClientRect();
                  var cs = window.getComputedStyle(el);
                  var visible = !!(cs && cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity || '1') > 0.08 && rect.width > 12 && rect.height > 12);
                  var rawHref = el.getAttribute('href') || el.getAttribute('data-url') || el.getAttribute('data-href') || '';
                  var absHref = '';
                  if (rawHref && !/^javascript:/i.test(rawHref) && rawHref !== '#') {
                    try { absHref = new URL(rawHref, window.location.href).href; } catch (e) { absHref = rawHref; }
                  }
                  if (absHref && (dlExtRx.test(absHref) || /^magnet:\?xt=/i.test(absHref))) {
                    if (downloads.indexOf(absHref) === -1) downloads.push(absHref);
                  }
                  if (!visible) continue;

                  var label = (el.innerText || el.value || el.getAttribute('aria-label') || el.getAttribute('title') || '').replace(/\s+/g, ' ').trim().slice(0, 100);
                  var tag = (el.tagName || '').toLowerCase();
                  if (tag === 'input' && (el.type || '').toLowerCase() === 'checkbox' && !label) {
                    var parentLabel = el.closest('label') || el.parentElement;
                    if (parentLabel) label = (parentLabel.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 80);
                  }
                  var idStr = (el.id || '').slice(0, 48);
                  var clsStr = (typeof el.className === 'string' ? el.className : '').slice(0, 80);
                  var disabled = !!el.disabled || el.getAttribute('aria-disabled') === 'true' || clsStr.toLowerCase().indexOf('disabled') !== -1;
                  var isSubmit = (tag === 'input' && ((el.type || '').toLowerCase() === 'submit' || (el.type || '').toLowerCase() === 'checkbox')) || (tag === 'button' && ((el.type || '').toLowerCase() === 'submit' || !!el.closest('form')));

                  var inAd = false;
                  var parent = el;
                  for (var d = 0; d < 4 && parent; d++) {
                    var pid = ((parent.id || '') + ' ' + (typeof parent.className === 'string' ? parent.className : '')).toLowerCase();
                    if (parent.tagName === 'INS' || pid.indexOf('adsbygoogle') !== -1 || pid.indexOf('ad-container') !== -1 || pid.indexOf('ad-banner') !== -1 || pid.indexOf('sponsored') !== -1) {
                      inAd = true; break;
                    }
                    parent = parent.parentElement;
                  }

                  var ext = false;
                  if (absHref && /^https?:\/\//i.test(absHref)) {
                    try { ext = (new URL(absHref).hostname || '').toLowerCase() !== curHost; } catch (e) {}
                  }

                  el.setAttribute('data-clipper-idx', String(candIdx));
                  var fp = tag + '|' + idStr + '|' + label.toLowerCase().slice(0, 40) + '|' + absHref.slice(0, 70);
                  candidates.push({
                    idx: candIdx,
                    fp: fp,
                    tag: tag,
                    label: label,
                    href: absHref,
                    id: idStr,
                    cls: clsStr,
                    submit: isSubmit,
                    disabled: disabled,
                    visible: visible,
                    inAd: inAd,
                    ext: ext,
                    area: Math.round(rect.width * rect.height),
                    vy: Math.round(rect.top)
                  });
                  candIdx++;
                  if (candidates.length >= 75) break;
                }

                // 5. Extract unlocked codes, keys, scripts, or readonly paste textareas
                var snippets = [];
                var codeNodes = document.querySelectorAll('pre, code, textarea, input[readonly], [class*="license"], [class*="key-box"], [id*="key"], [class*="code-box"]');
                for (var k = 0; k < Math.min(codeNodes.length, 25); k++) {
                  var cn = codeNodes[k];
                  var cr = cn.getBoundingClientRect();
                  if (cr.width <= 10 || cr.height <= 10) continue;
                  var val = (cn.tagName === 'TEXTAREA' || cn.tagName === 'INPUT') ? (cn.value || '') : (cn.innerText || '');
                  val = val.trim();
                  if (val.length >= 8 && val.length <= 4000) {
                    var low = val.toLowerCase();
                    if (low.indexOf('cookie') === -1 && low.indexOf('function(') !== 0) {
                      snippets.push({
                        kind: (cn.tagName === 'INPUT' || val.length <= 64) ? 'key' : 'code',
                        content: val.slice(0, 1800),
                        hint: (cn.tagName || '').toLowerCase() + (cn.id ? '#' + cn.id : '')
                      });
                    }
                  }
                }

                var xhrUrls = (window.__clipperAutoState && window.__clipperAutoState.xhrUrls) ? window.__clipperAutoState.xhrUrls.slice(-20) : [];
                var maxScrollY = Math.max(0, (document.documentElement.scrollHeight || document.body.scrollHeight || 0) - vh);
                var domSig = String(candidates.length) + ':' + candidates.slice(0, 8).map(function(c){ return c.label.slice(0, 14); }).join('|') + ':' + String(downloads.length) + ':' + String(snippets.length);

                return JSON.stringify({
                  url: window.location.href || '',
                  title: (document.title || '').slice(0, 140),
                  readyState: document.readyState || 'complete',
                  stepBadge: stepBadge,
                  countdown: countdown,
                  captcha: captcha,
                  captchaProvider: captchaProvider,
                  overlaysRemoved: overlaysRemoved,
                  scrollY: Math.round(window.scrollY || window.pageYOffset || 0),
                  maxScrollY: Math.round(maxScrollY),
                  domSig: domSig,
                  candidates: candidates,
                  downloads: downloads.slice(0, 15),
                  xhrUrls: xhrUrls,
                  snippets: snippets.slice(0, 8),
                  bodySample: bodySample
                });
              } catch (err) {
                return JSON.stringify({ url: window.location.href || '', title: '', readyState: 'error', candidates: [], downloads: [], xhrUrls: [], snippets: [] });
              }
            })();
        """.trimIndent()
    }

    fun buildClickCandidateJs(index: Int): String {
        val safeIdx = index.coerceAtLeast(0)
        return """
            (function() {
              try {
                var el = document.querySelector('[data-clipper-idx="$safeIdx"]');
                if (!el) return 'not_found';
                el.scrollIntoView({ behavior: 'smooth', block: 'center' });
                try {
                  el.style.outline = '3px solid #E11D48';
                  el.style.outlineOffset = '2px';
                } catch (e) {}
                try { el.focus(); } catch (e) {}
                var opts = { bubbles: true, cancelable: true, view: window };
                try { el.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch (e) {}
                try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (e) {}
                try { el.dispatchEvent(new PointerEvent('pointerup', opts)); } catch (e) {}
                try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (e) {}
                el.click();
                var tag = (el.tagName || '').toLowerCase();
                var isSubmit = (tag === 'input' && (el.type || '').toLowerCase() === 'submit') || (tag === 'button' && (el.type || '').toLowerCase() === 'submit');
                if (isSubmit && el.form && typeof el.form.requestSubmit === 'function') {
                  try { el.form.requestSubmit(el); } catch (e) {}
                }
                return 'clicked';
              } catch (e) {
                return 'error';
              }
            })();
        """.trimIndent()
    }

    fun buildScrollJs(targetY: Int): String {
        val safeY = targetY.coerceIn(0, 200_000)
        return """
            (function() {
              try {
                window.scrollTo({ top: $safeY, behavior: 'smooth' });
                return 'scrolled';
              } catch (e) {
                window.scrollTo(0, $safeY);
                return 'scrolled';
              }
            })();
        """.trimIndent()
    }
}
