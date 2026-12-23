package com.luminalabs.Vella;
import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.*;
import org.json.JSONObject;

// Commands: read | click <text> | fill <field> = <value>
public class BrowserActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        EditText cmd = new EditText(this);
        cmd.setHint("read, click Next, fill name = vella");
        Button go = new Button(this);
        go.setText("Do");
        WebView web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) {
                return !"https".equals(r.getUrl().getScheme());
            }
        });
        go.setOnClickListener(v -> {
            String c = cmd.getText().toString().trim(), js = null;
            if (c.equals("read")) js = "document.body.innerText.slice(0,3000)";
            else if (c.startsWith("click "))
                js = "(()=>{const t=" + JSONObject.quote(c.substring(6).toLowerCase())
                    + ";const e=[...document.querySelectorAll('a,button,input[type=submit]')]"
                    + ".find(x=>(x.innerText||x.value||'').toLowerCase().includes(t));"
                    + "if(e)e.click();return e?'clicked':'not found'})()";
            else if (c.startsWith("fill ") && c.contains("=")) {
                String[] p = c.substring(5).split("=", 2);
                js = "(()=>{const k=" + JSONObject.quote(p[0].trim().toLowerCase())
                    + ";const e=[...document.querySelectorAll('input,textarea')]"
                    + ".find(x=>x.type!=='password'&&(x.name+' '+x.id+' '+x.placeholder).toLowerCase().includes(k));"
                    + "if(!e)return 'not found';e.focus();e.value=" + JSONObject.quote(p[1].trim())
                    + ";e.dispatchEvent(new Event('input',{bubbles:true}));return 'filled'})()";
            }
            if (js != null) web.evaluateJavascript(js, r ->
                new android.app.AlertDialog.Builder(this).setMessage(r).show());
        });
        root.addView(cmd);
        root.addView(go);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        web.loadUrl(getIntent().getDataString());
    }
}