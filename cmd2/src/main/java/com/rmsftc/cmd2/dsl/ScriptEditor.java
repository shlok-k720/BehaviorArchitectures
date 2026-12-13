package com.rmsftc.cmd2.dsl;

import com.rmsftc.cmd2.validation.Validate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Generates a standalone HTML editor for your text scripts, built from
 * your verb registry: verb autocomplete, syntax highlighting, and the
 * same checks as {@link TextScript#check} running live as you type —
 * including typed-verb argument types, so {@code spinup fast} is
 * flagged in the editor, not on the robot.
 * Save the HTML to a file and open it in any browser — no server, no
 * internet. Copy the finished script back into your code or script file.
 *
 * <pre>
 * String html = ScriptEditor.html(verbs, ScriptSyntax.defaults(), currentScript);
 * Files.write(Paths.get("auto-editor.html"), html.getBytes(UTF_8));
 * </pre>
 */
public final class ScriptEditor {
    private ScriptEditor() {
    }

    public static String html(VerbRegistry verbs, String initialScript) {
        return html(verbs, ScriptSyntax.defaults(), initialScript);
    }

    public static String html(VerbRegistry verbs, ScriptSyntax syntax, String initialScript) {
        Validate.notNull(verbs, "ScriptEditor.html verbs");
        Validate.notNull(syntax, "ScriptEditor.html syntax");
        List<String> names = new ArrayList<>(verbs.verbs());
        Collections.sort(names);
        StringBuilder verbJson = new StringBuilder("[");
        StringBuilder typeJson = new StringBuilder("{");
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) {
                verbJson.append(",");
                typeJson.append(",");
            }
            verbJson.append('"').append(escapeJson(names.get(i))).append('"');
            typeJson.append('"').append(escapeJson(names.get(i))).append("\":\"")
                    .append(verbs.argType(names.get(i)).name()).append('"');
        }
        verbJson.append("]");
        typeJson.append("}");

        return TEMPLATE
                .replace("__VERBS__", verbJson.toString())
                .replace("__VERBTYPES__", typeJson.toString())
                .replace("__COMMENT__", escapeJson(syntax.comment))
                .replace("__BLOCKCOMMENT__", escapeJson(syntax.blockComment))
                .replace("__PARALLEL__", escapeJson(syntax.parallelKeyword))
                .replace("__REPEAT__", escapeJson(syntax.repeatKeyword))
                .replace("__WAIT__", escapeJson(syntax.waitKeyword))
                .replace("__OPEN__", escapeJson(syntax.blockOpen))
                .replace("__CLOSE__", escapeJson(syntax.blockClose))
                .replace("__INITIAL__", escapeHtml(initialScript == null ? "" : initialScript));
    }

    private static String escapeJson(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static final String TEMPLATE =
            "<!DOCTYPE html>\n<html><head><meta charset=\"utf-8\">"
            + "<title>Auto Script Editor</title><style>"
            + "body{font-family:system-ui;margin:20px;background:#111;color:#eee}"
            + "textarea{width:100%;height:320px;background:#1c1c1c;color:#eee;"
            + "font-family:ui-monospace,monospace;font-size:15px;padding:10px;box-sizing:border-box}"
            + "#problems{white-space:pre-wrap;color:#ff8080;font-family:ui-monospace,monospace}"
            + "#ok{color:#7dd87d}button{margin:6px 6px 6px 0;padding:8px 14px}"
            + ".verb{display:inline-block;background:#2a2a2a;border-radius:10px;"
            + "padding:2px 10px;margin:2px;cursor:pointer;font-family:ui-monospace,monospace}"
            + "</style></head><body>"
            + "<h2>Auto Script Editor</h2><div id=\"verbs\"></div>"
            + "<textarea id=\"script\" spellcheck=\"false\">__INITIAL__</textarea>"
            + "<div><button onclick=\"download()\">Download script</button>"
            + "<button onclick=\"copyScript()\">Copy</button></div>"
            + "<div id=\"ok\"></div><div id=\"problems\"></div>"
            + "<script>"
            + "const VERBS=__VERBS__,VERBTYPES=__VERBTYPES__;"
            + "const COMMENT=\"__COMMENT__\",BLOCKCOMMENT=\"__BLOCKCOMMENT__\",PARALLEL=\"__PARALLEL__\",REPEAT=\"__REPEAT__\","
            + "WAIT=\"__WAIT__\",OPEN=\"__OPEN__\",CLOSE=\"__CLOSE__\";"
            + "const verbsEl=document.getElementById('verbs');"
            + "VERBS.concat([PARALLEL,REPEAT,WAIT]).forEach(v=>{"
            + "const s=document.createElement('span');s.className='verb';s.textContent=v;"
            + "s.onclick=()=>insert(v+' ');verbsEl.appendChild(s);});"
            + "const ta=document.getElementById('script');"
            + "function insert(t){const p=ta.selectionStart;"
            + "ta.value=ta.value.slice(0,p)+t+ta.value.slice(p);ta.focus();check();}"
            + "function cleanLines(){let inBlock=false,blockStart=0;const out=[];"
            + "ta.value.split(/\\r?\\n/).forEach((raw,i)=>{let kept='',pos=0;"
            + "while(pos<raw.length){if(inBlock){const end=BLOCKCOMMENT?raw.indexOf(BLOCKCOMMENT,pos):-1;"
            + "if(end<0)pos=raw.length;else{inBlock=false;pos=end+BLOCKCOMMENT.length;}}"
            + "else{const start=BLOCKCOMMENT?raw.indexOf(BLOCKCOMMENT,pos):-1;"
            + "const lc=raw.indexOf(COMMENT,pos);"
            + "if(lc>=0&&(start<0||lc<start)){kept+=raw.slice(pos,lc);pos=raw.length;}"
            + "else if(start>=0){kept+=raw.slice(pos,start);inBlock=true;blockStart=i+1;pos=start+BLOCKCOMMENT.length;}"
            + "else{kept+=raw.slice(pos);pos=raw.length;}}}"
            + "out.push({text:kept.trim(),n:i+1});});"
            + "if(inBlock)out.push({text:'\\u0000',n:blockStart});return out;}"
            + "function check(){const problems=[];let depth=0;"
            + "cleanLines().forEach(({text:line,n})=>{"
            + "if(line==='\\u0000'){problems.push('line '+n+': unclosed multiline comment');return;}"
            + "if(!line)return;"
            + "if(line===CLOSE){depth--;if(depth<0){problems.push('line '+n+': '+CLOSE+' with no open block');depth=0;}return;}"
            + "const parts=line.split(/\\s+/);let head=parts[0];"
            + "let open=parts[parts.length-1]===OPEN||head.endsWith(OPEN);"
            + "if(head.endsWith(OPEN))head=head.slice(0,-OPEN.length);"
            + "const args=parts.slice(1).filter(a=>a!==OPEN);"
            + "if(head===PARALLEL){depth++;if(args.length)problems.push('line '+n+': trailing tokens after '+PARALLEL);"
            + "else if(!open)problems.push('line '+n+': '+PARALLEL+' needs a block-open');}"
            + "else if(head===REPEAT){depth++;"
            + "if(!/^\\d+$/.test(args[0]||''))problems.push('line '+n+': '+REPEAT+' needs a non-negative count');"
            + "else if(args.length>1)problems.push('line '+n+': trailing tokens after '+REPEAT+' '+args[0]);"
            + "else if(!open)problems.push('line '+n+': '+REPEAT+' '+args[0]+' needs a block-open');}"
            + "else if(head===WAIT){"
            + "if(!/^\\d+$/.test(args[0]||''))problems.push('line '+n+': '+WAIT+' needs non-negative milliseconds');"
            + "else if(args.length>1||open)problems.push('line '+n+': trailing tokens after '+WAIT+' '+args[0]);}"
            + "else if(!VERBS.includes(head))problems.push('line '+n+': unknown verb '+head);"
            + "else{const t=VERBTYPES[head];"
            + "if(t==='NONE'&&args.length)problems.push('line '+n+': verb '+head+' takes no arguments');"
            + "else if(t&&t!=='ANY'&&t!=='NONE'){"
            + "if(args.length!==1)problems.push('line '+n+': verb '+head+' needs one argument');"
            + "else if((t==='INT'||t==='LONG')&&!/^[+-]?\\d+$/.test(args[0]))"
            + "problems.push('line '+n+': verb '+head+' needs an integer argument, got '+args[0]);"
            + "else if(t==='DOUBLE'&&!/^[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?$/.test(args[0]))"
            + "problems.push('line '+n+': verb '+head+' needs a number argument, got '+args[0]);"
            + "else if(t==='BOOLEAN'&&!/^(true|false)$/i.test(args[0]))"
            + "problems.push('line '+n+': verb '+head+' needs true or false, got '+args[0]);}}});"
            + "if(depth>0)problems.push('unclosed block: '+depth+' '+OPEN+' without '+CLOSE);"
            + "document.getElementById('problems').textContent=problems.join('\\n');"
            + "document.getElementById('ok').textContent=problems.length?'':'Script checks out.';}"
            + "ta.addEventListener('input',check);check();"
            + "function download(){const a=document.createElement('a');"
            + "a.href=URL.createObjectURL(new Blob([ta.value],{type:'text/plain'}));"
            + "a.download='auto.txt';a.click();}"
            + "function copyScript(){navigator.clipboard.writeText(ta.value);}"
            + "</script></body></html>";
}
