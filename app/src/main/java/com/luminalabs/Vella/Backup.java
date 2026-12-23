package com.luminalabs.Vella;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.*;

// File layout: 16-byte salt, 12-byte IV, AES-256-GCM data
class Backup {
    private static Cipher cipher(int mode, char[] pass, byte[] salt, byte[] iv) throws Exception {
        byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(new PBEKeySpec(pass, salt, 310000, 256)).getEncoded();
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        return c;
    }
    static byte[] seal(byte[] plain, char[] pass) throws Exception {
        byte[] salt = new byte[16], iv = new byte[12];
        SecureRandom r = new SecureRandom();
        r.nextBytes(salt);
        r.nextBytes(iv);
        byte[] data = cipher(Cipher.ENCRYPT_MODE, pass, salt, iv).doFinal(plain);
        byte[] out = Arrays.copyOf(salt, 28 + data.length);
        System.arraycopy(iv, 0, out, 16, 12);
        System.arraycopy(data, 0, out, 28, data.length);
        return out;
    }
    static byte[] open(byte[] file, char[] pass) throws Exception {
        return cipher(Cipher.DECRYPT_MODE, pass, Arrays.copyOf(file, 16), Arrays.copyOfRange(file, 16, 28))
            .doFinal(file, 28, file.length - 28);
    }
}

