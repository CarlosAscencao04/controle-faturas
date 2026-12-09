package br.com.techpoint.mobile;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.security.KeyStore;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/** Per-technician encrypted pending events in private app storage. No backup or external storage. */
final class JourneyStore {
    private static final String ALIAS="techpoint.journey24.aes";
    private final AtomicFile file;
    JourneyStore(Context ctx,int tech){this(ctx,tech,"jornada24_"+tech+".bin");}
    JourneyStore(Context ctx,int tech,String name){if(tech<=0||!name.matches("[a-zA-Z0-9_.-]+"))throw new IllegalArgumentException();file=new AtomicFile(new File(ctx.getNoBackupFilesDir(),name));}
    private SecretKey key() throws Exception {KeyStore s=KeyStore.getInstance("AndroidKeyStore");s.load(null);if(s.containsAlias(ALIAS))return (SecretKey)s.getKey(ALIAS,null);KeyGenerator g=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());return g.generateKey();}
    JSONObject read() throws Exception {byte[] raw;try{raw=file.readFully();}catch(FileNotFoundException e){return null;}if(raw.length<29||raw.length>2500000)throw new IOException("Fila local inválida");Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,raw,0,12));return new JSONObject(new String(c.doFinal(raw,12,raw.length-12),StandardCharsets.UTF_8));}
    void save(JSONObject obj) throws Exception {Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,key());byte[] iv=c.getIV();if(iv.length!=12)throw new IOException("IV inválido");byte[] encrypted=c.doFinal(obj.toString().getBytes(StandardCharsets.UTF_8));FileOutputStream out=file.startWrite();try{out.write(iv);out.write(encrypted);file.finishWrite(out);}catch(Exception e){file.failWrite(out);throw e;}}
    void clear(){file.delete();}
}
