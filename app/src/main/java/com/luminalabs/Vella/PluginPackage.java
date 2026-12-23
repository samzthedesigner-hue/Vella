package com.luminalabs.Vella;
import android.util.Base64;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import org.json.JSONObject;

// {"name","version","permissions":[],"dex":base64,"signature":base64}
// ECDSA signature over: name + "\n" + version + "\n" + dex
class PluginPackage {
    static byte[] verify(JSONObject o, String publisherKey) throws Exception {
        if (o.getJSONArray("permissions").length() > 0)
            throw new SecurityException("Plugins get no permissions");
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initVerify(KeyFactory.getInstance("EC").generatePublic(
            new X509EncodedKeySpec(Base64.decode(publisherKey, 0))));
        String signed = o.getString("name") + "\n" + o.getString("version") + "\n" + o.getString("dex");
        s.update(signed.getBytes("UTF-8"));
        if (!s.verify(Base64.decode(o.getString("signature"), 0)))
            throw new SecurityException("Bad signature");
        return Base64.decode(o.getString("dex"), 0);
    }
}

