package cn.huanliu.watch;
import android.content.Context;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

/** The profile and optional refresh URL share one encrypted atomic record. */
final class Vault {
    static final String KEY="huanliu.profile.v1";
    private final File dir;
    Vault(Context context){dir=context.getNoBackupFilesDir();}
    private AtomicFile data(int slot){
        return new AtomicFile(new File(dir,Library.key(slot,"watch.bin")));
    }
    static KeyStore store()throws Exception{
        KeyStore k=KeyStore.getInstance("AndroidKeyStore");k.load(null);return k;
    }
    private SecretKey key(boolean create)throws Exception{
        KeyStore ks=store();
        if(ks.containsAlias(KEY))return (SecretKey)ks.getKey(KEY,null);
        if(!create)throw new IOException();
        KeyGenerator gen=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return gen.generateKey();
    }
    boolean exists(int slot){return data(slot).getBaseFile().exists();}
    boolean[] occupied(){
        boolean[] result=new boolean[Library.LIMIT];
        for(int i=0;i<result.length;i++)result[i]=exists(i);
        return result;
    }
    void remove(int slot)throws Exception{
        data(slot).delete();
        if(exists(slot))throw new IOException("delete");
        if(Library.first(occupied(),true)<0)store().deleteEntry(KEY);
    }
    void save(int slot,Profile p,String url)throws Exception{
        AtomicFile data=data(slot);
        ByteArrayOutputStream raw=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(raw);
        out.writeUTF(url);out.write(p.stored());out.close();
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");aes.init(Cipher.ENCRYPT_MODE,key(true));
        if(slot>0)aes.updateAAD(new byte[]{(byte)slot});
        byte[] enc=aes.doFinal(raw.toByteArray());
        FileOutputStream f=data.startWrite();
        try{f.write(aes.getIV());f.write(enc);data.finishWrite(f);}
        catch(IOException e){data.failWrite(f);throw e;}
    }
    static final class Saved {Profile profile;String url;}
    Saved load(int slot)throws Exception{
        byte[] encrypted=data(slot).readFully();
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,encrypted,0,12));
        if(slot>0)aes.updateAAD(new byte[]{(byte)slot});
        byte[] raw=aes.doFinal(encrypted,12,encrypted.length-12);
        try(DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw))){
            Saved saved=new Saved();saved.url=in.readUTF();saved.profile=Profile.parse(Profile.read(in),false);
            return saved;
        }finally{Arrays.fill(raw,(byte)0);}
    }
}
