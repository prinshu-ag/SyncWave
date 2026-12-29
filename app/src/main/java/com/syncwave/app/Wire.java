package com.syncwave.app;

import java.io.*;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

// Each direction authenticates the receiver's fresh random challenge.
public final class Wire {
    private final DataInputStream in;
    private final DataOutputStream out;
    private final SecretKeySpec key;
    private final byte[] local=new byte[16], remote=new byte[16];
    private final SecureRandom rng=new SecureRandom();
    private long sent,received;
    public Wire(InputStream input,OutputStream output,String secret) throws IOException,GeneralSecurityException {
        in=new DataInputStream(input);
        out=new DataOutputStream(output);
        key=new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(secret.getBytes(StandardCharsets.UTF_8)),"AES");
        rng.nextBytes(local);
        out.write(local);
        out.flush();
    }
    public void handshake() throws IOException {in.readFully(remote);}
    private Cipher cipher(int mode,byte[] iv,byte[] challenge,long seq) throws GeneralSecurityException {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,key,new GCMParameterSpec(128,iv));
        c.updateAAD(ByteBuffer.allocate(24).put(challenge).putLong(seq).array());
        return c;
    }
    public synchronized void send(String message) throws IOException,GeneralSecurityException {
        byte[] iv=new byte[12];
        rng.nextBytes(iv);
        byte[] data=cipher(Cipher.ENCRYPT_MODE,iv,remote,++sent).doFinal(message.getBytes(StandardCharsets.UTF_8));
        if(data.length>65536) throw new IOException("Frame too large");
        out.writeInt(data.length);
        out.write(iv);
        out.write(data);
        out.flush();
    }
    public String read() throws IOException,GeneralSecurityException {
        int length=in.readInt();
        if(length<16 || length>65536) throw new IOException("Invalid frame");
        byte[] iv=new byte[12],data=new byte[length];
        in.readFully(iv);
        in.readFully(data);
        return new String(cipher(Cipher.DECRYPT_MODE,iv,local,++received).doFinal(data),StandardCharsets.UTF_8);
    }
}
