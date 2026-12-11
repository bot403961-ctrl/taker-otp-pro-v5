package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.ValueCallback;
import android.webkit.WebView;

import org.json.JSONObject;
import org.json.JSONTokener;

/**
 * BACKUP "Fill" button (6.1.4, user order 2026-12-10 ~00:36 CAT,
 * trigger clarified ~00:38 CAT): a small button in the app + every
 * floating window. It fills ONLY his own saved Signup Preset data
 * (name, password, gender, country — the values HE saved himself in
 * Signup Presets) into the currently open signup form.
 *
 * PRESS-ONLY. The single entry point is
 * {@link #fillOnUserPress(Context, WebView)} and it is called ONLY
 * from a Fill button OnClickListener — the user presses it himself.
 * It is NEVER called from onPageFinished, timers, the Agent, or any
 * background work: there is no other call site, and the fill never
 * runs on its own. Once he presses, the filling itself runs
 * automatically (fills the preset into the open form) — that is the
 * button's whole job.
 *
 * HARD LIMITS (enforced here, in the JavaScript, and by the fact
 * that no other call site exists):
 *   - NEVER fills an OTP / verification code anywhere: any field
 *     whose name/id/placeholder/autocomplete looks like otp, code,
 *     verification, 2fa, token, captcha, pin or sms is skipped.
 *   - NEVER fills a login form: the page must show a signup field
 *     (first name, last name, full name, birthday or gender) or
 *     nothing is filled at all.
 *   - NEVER clicks anything: the script only sets input values
 *     (never .click(), never form.submit()).
 *   - NEVER creates an account: it only fills fields; he checks
 *     them and submits himself.
 *   - NEVER overwrites what he typed: only EMPTY fields are filled.
 *   - The code is always HIS: he requests the OTP code and enters
 *     it himself — this helper never touches codes at all.
 *   - No fingerprint spoofing, no OTP-monitor hooks, no fake/dead
 *     buttons: the button is real, and when there is nothing to
 *     fill it says so plainly.
 */
public final class PresetFiller {

    private static final String PREFS = "taker_tools_web";

    private PresetFiller() {}

    /** The ONLY entry point. Call ONLY from a Fill button press. */
    public static void fillOnUserPress(final Context ctx,
                                       final WebView webView) {
        if (ctx == null) return;
        if (webView == null || webView.getUrl() == null) {
            UiKit.toast(ctx, Lang.t("Open a signup page first"));
            return;
        }
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        final String name0 = p.getString("preset_name", "").trim();
        final String pass0 = p.getString("preset_password", "");
        final String gender0 = p.getString("preset_gender", "").trim();
        final String country0 = p.getString("preset_country", "").trim();
        String name = name0;
        String pass = pass0;
        String gender = gender0;
        String country = country0;
        if (name.length() == 0 && pass.length() == 0
                && gender.length() == 0 && country.length() == 0) {
            // 6.1.22: no Presets window any more — preparing signup
            // data is the AGENT's job. Let the Agent prepare a preset
            // now, then carry on and fill it (don't return).
            AgentPreset.ensurePreset(ctx, null);
            name = p.getString("preset_name", "").trim();
            pass = p.getString("preset_password", "");
            gender = p.getString("preset_gender", "").trim();
            country = p.getString("preset_country", "").trim();
            if (name.length() == 0 && pass.length() == 0) {
                UiKit.toastLong(ctx, Lang.t("Could not prepare signup data — try again"));
                return;
            }
        }
        String first = name;
        String last = "";
        int sp = name.indexOf(' ');
        if (sp > 0) {
            first = name.substring(0, sp);
            last = name.substring(sp + 1).trim();
        }
        // %1$s full name, %2$s first, %3$s last, %4$s password,
        // %5$s gender (lowercase), %6$s country.
        String js = String.format(JS_TEMPLATE,
                JSONObject.quote(name),
                JSONObject.quote(first),
                JSONObject.quote(last),
                JSONObject.quote(pass),
                JSONObject.quote(gender.toLowerCase(
                        java.util.Locale.US)),
                JSONObject.quote(country));
        try {
            webView.evaluateJavascript(js, new ValueCallback<String>() {
                @Override
                public void onReceiveValue(String result) {
                    reportResult(ctx, result);
                }
            });
        } catch (Exception e) {
            UiKit.toastLong(ctx, Lang.t("Fill failed — try again"));
        }
    }

    private static void reportResult(Context ctx, String result) {
        boolean signup = false;
        int filled = 0;
        boolean ok = false;
        if (result != null) {
            try {
                Object outer = new JSONTokener(result).nextValue();
                String inner = outer instanceof String
                        ? (String) outer : result;
                JSONObject r = new JSONObject(inner);
                signup = r.optBoolean("signup", false);
                filled = r.optInt("filled", 0);
                ok = true;
            } catch (Exception ignored) {
            }
        }
        if (!ok) {
            UiKit.toastLong(ctx, Lang.t("Fill failed — try again"));
            return;
        }
        if (!signup) {
            UiKit.toastLong(ctx, Lang.t("This is not a signup form — "
                    + "Fill only works on signup forms"));
            return;
        }
        if (filled == 0) {
            UiKit.toastLong(ctx, Lang.t("Nothing to fill here"));
            return;
        }
        UiKit.toastLong(ctx, Lang.tf("Filled %d field(s) — check them, "
                + "then submit yourself", filled));
    }

    /** The page script. Rules, in order:
     *  1. BANNED fields are never touched (otp/code/verification/2fa/
     *     token/captcha/pin/sms/one-time/auth in name/id/placeholder/
     *     autocomplete/type). Hidden, disabled, read-only, submit,
     *     file, checkbox and invisible fields are skipped too.
     *  2. SIGNUP GATE: the page must have a signup field (first name,
     *     last name, full name, a field literally named "name",
     *     birthday or gender). A login page has none of these, so
     *     nothing is ever filled into a login form.
     *  3. Only EMPTY fields are filled — never overwrite his typing.
     *  4. Values are set through the native setter + input/change
     *     events (so React-style pages register them). No .click(),
     *     no submit — ever. */
    private static final String JS_TEMPLATE =
        "(function(){"
        + "var BANNED=/otp|code|verif|2fa|two[-_ ]?factor|token|captcha|pin|sms|one[-_ ]?time|auth/i;"
        + "function sig(el){return ((el.name||'')+' '+(el.id||'')+' '+(el.placeholder||'')+' '+(el.getAttribute('autocomplete')||'')+' '+(el.type||'')).toLowerCase();}"
        + "function vis(el){try{return !!(el.offsetWidth||el.offsetHeight);}catch(e){return false;}}"
        + "function setVal(el,v){"
        + "try{"
        + "var proto=el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;"
        + "var d=Object.getOwnPropertyDescriptor(proto,'value');"
        + "if(d&&d.set){d.set.call(el,v);}else{el.value=v;}"
        + "el.dispatchEvent(new Event('input',{bubbles:true}));"
        + "el.dispatchEvent(new Event('change',{bubbles:true}));"
        + "return true;}catch(e){return false;}}"
        + "function fire(el){try{el.dispatchEvent(new Event('change',{bubbles:true}));}catch(e){}}"
        + "var all=Array.prototype.slice.call(document.querySelectorAll('input,select,textarea'));"
        + "var fields=all.filter(function(el){"
        + "if(el.disabled||el.readOnly)return false;"
        + "var t=(el.type||'').toLowerCase();"
        + "if(t==='hidden'||t==='submit'||t==='button'||t==='file'||t==='checkbox')return false;"
        + "if(!vis(el))return false;"
        + "if(BANNED.test(sig(el)))return false;"
        + "return true;});"
        + "function hasRe(re){for(var i=0;i<fields.length;i++){if(re.test(sig(fields[i])))return true;}return false;}"
        + "function hasNameField(){for(var i=0;i<fields.length;i++){var el=fields[i];if(el.name==='name'||el.id==='name')return true;}return false;}"
        + "var signup=hasRe(/first.?name|fname|given.?name/)||hasRe(/last.?name|lname|family.?name|surname/)||hasRe(/full.?name|fullname/)||hasNameField()||hasRe(/birth|dob|date.?of.?birth/)||hasRe(/gender|\\bsex\\b/);"
        + "if(!signup)return JSON.stringify({signup:false,filled:0});"
        + "var filled=0;"
        + "function fillText(re,v,acMust){"
        + "if(!v)return;"
        + "for(var i=0;i<fields.length;i++){"
        + "var el=fields[i];"
        + "if(el.tagName==='SELECT'||el.tagName==='TEXTAREA')continue;"
        + "var t=(el.type||'').toLowerCase();"
        + "if(t==='radio')continue;"
        + "if(el.value&&el.value.trim()!=='')continue;"
        + "var ac=(el.getAttribute('autocomplete')||'').toLowerCase();"
        + "if(ac==='current-password')continue;"
        + "if(acMust&&ac!==acMust)continue;"
        + "if(!re.test(sig(el)))continue;"
        + "if(setVal(el,v)){filled++;return;}}}"
        + "function fillNameExact(v){"
        + "if(!v)return;"
        + "for(var i=0;i<fields.length;i++){"
        + "var el=fields[i];"
        + "if(el.tagName!=='INPUT')continue;"
        + "if(el.value&&el.value.trim()!=='')continue;"
        + "if(el.name==='name'||el.id==='name'){if(setVal(el,v)){filled++;return;}}}}"
        + "fillText(/first.?name|fname|given.?name/,%2$s,null);"
        + "fillText(/last.?name|lname|family.?name|surname/,%3$s,null);"
        + "fillText(/full.?name|fullname/,%1$s,null);"
        + "fillNameExact(%1$s);"
        + "fillText(/passw/,%4$s,'new-password');"
        + "fillText(/passw/,%4$s,null);"
        + "(function(){"
        + "var g=%5$s;if(!g)return;"
        + "for(var i=0;i<fields.length;i++){"
        + "var el=fields[i];"
        + "if(el.tagName!=='SELECT')continue;"
        + "if(!/gender|\\bsex\\b/.test(sig(el)))continue;"
        + "if(el.value&&el.value.trim()!=='')continue;"
        + "for(var j=0;j<el.options.length;j++){"
        + "var o=el.options[j];"
        + "var txt=((o.text||'')+' '+(o.value||'')).toLowerCase();"
        + "if(txt.indexOf(g)>=0){el.value=o.value;fire(el);filled++;return;}}}})();"
        + "(function(){"
        + "var g=%5$s;if(!g)return;"
        + "var radios=fields.filter(function(el){return (el.type||'').toLowerCase()==='radio'&&/gender|\\bsex\\b/.test(sig(el));});"
        + "if(radios.length===0)return;"
        + "var anyChecked=false;"
        + "for(var i=0;i<radios.length;i++){if(radios[i].checked){anyChecked=true;break;}}"
        + "if(anyChecked)return;"
        + "for(var i=0;i<radios.length;i++){"
        + "var el=radios[i];"
        + "var v=(el.value||'').toLowerCase();"
        + "if(v===g||v===(g==='male'?'m':'f')){el.checked=true;fire(el);filled++;return;}"
        + "var labs=el.labels?Array.prototype.slice.call(el.labels):[];"
        + "for(var k=0;k<labs.length;k++){"
        + "if(((labs[k].textContent)||'').toLowerCase().indexOf(g)>=0){el.checked=true;fire(el);filled++;return;}}}})();"
        + "(function(){"
        + "var want=%6$s;if(!want)return;"
        + "want=want.toLowerCase();"
        + "for(var i=0;i<fields.length;i++){"
        + "var el=fields[i];"
        + "if(el.tagName!=='SELECT')continue;"
        + "if(!/country/.test(sig(el)))continue;"
        + "if(el.value&&el.value.trim()!=='')continue;"
        + "for(var j=0;j<el.options.length;j++){"
        + "var o=el.options[j];"
        + "var txt=((o.text||'')+' '+(o.value||'')).toLowerCase().trim();"
        + "if(txt.length===0)continue;"
        + "if(txt.indexOf(want)>=0||want.indexOf(txt)>=0){el.value=o.value;fire(el);filled++;return;}}}})();"
        + "return JSON.stringify({signup:true,filled:filled});"
        + "})()";
}
