package com.syncwave.app;

import java.nio.*;
import java.io.IOException;

// Canonical RIFF PCM, 16-bit mono/stereo. No optional header chunks.
public final class Pcm {
    public final int rate, frame;
    public final long size;
    public Pcm(byte[] header) throws IOException {
        if(header.length<44) throw new IOException("Short header");
        ByteBuffer h=ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        rate=h.getInt(24);
        frame=h.getShort(22)*2;
        size=44L+Integer.toUnsignedLong(h.getInt(40));
        if(h.getInt(0)!=0x46464952 || h.getInt(8)!=0x45564157 ||
           h.getInt(12)!=0x20746d66 || h.getInt(16)!=16 || h.getShort(20)!=1 ||
           (frame!=2 && frame!=4) || rate<8000 || rate>96000 ||
           h.getInt(28)!=rate*frame || h.getShort(32)!=frame || h.getShort(34)!=16 ||
           h.getInt(36)!=0x61746164 || size>Sync.LIMIT || size<=44 || (size-44)%frame!=0)
            throw new IOException("Expected canonical PCM WAV");
    }
    public long micros(long bytes) { return Math.max(0L,bytes-44)/frame*1000000L/rate; }
    public boolean buffered(long bytes) { return bytes==size || micros(bytes)>=6000000L; }
}
