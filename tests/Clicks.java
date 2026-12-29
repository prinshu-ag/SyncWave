import java.io.*;
import java.nio.*;
import com.syncwave.app.Pcm;
public class Clicks {
    public static void main(String[] args) throws Exception {
        int seconds=Integer.parseInt(args[0]);
        if(seconds<7 || seconds>600) throw new IllegalArgumentException();
        int bytes=seconds*96000;
        ByteBuffer h=ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(0x46464952).putInt(bytes+36).putInt(0x45564157).putInt(0x20746d66)
         .putInt(16).putShort((short)1).putShort((short)1).putInt(48000)
         .putInt(96000).putShort((short)2).putShort((short)16).putInt(0x61746164).putInt(bytes);
        Pcm pcm=new Pcm(h.array());
        assert pcm.size==bytes+44L;
        assert pcm.micros(96044)==1000000;
        assert !pcm.buffered(576043) && pcm.buffered(576044);
        byte[] invalid=h.array().clone();
        invalid[20]=3;
        try {new Pcm(invalid); throw new AssertionError();} catch(IOException expected) {}
        ByteBuffer one=ByteBuffer.allocate(96000).order(ByteOrder.LITTLE_ENDIAN);
        for(int i=0;i<96;i++) one.putShort(48000+2*i,(short)((i%12<6?1:-1)*(96-i)*64));
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream("build/clicks-"+seconds+"s.wav"))) {
            out.write(h.array());
            for(int i=0;i<seconds;i++) out.write(one.array());
        }
        System.out.println("PASS PCM timestamps, prebuffer, validation and "+seconds+" s test signal");
    }
}
