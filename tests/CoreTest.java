import com.syncwave.app.*;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

public class CoreTest {
    public static void main(String[] args) throws Exception {
        Sync clock=new Sync();
        for(int i=0;i<10;i++) {
            long t=i*500L;
            int lag=i%2==0?5:140;
            boolean valid=clock.add(t,t+705,t+707,t+lag+7);
            assert valid==(i>=4);
        }
        assert clock.offset==700 && clock.rtt==10 && clock.jitter==0;
        assert !clock.add(0,0,0,2000);
        assert clock.local(9000,30)==8270;
        Sync slow=new Sync();
        for (int i=0;i<60;i++) {
            long start=i*1000L, offset=-300+i;
            slow.add(start,start+offset+4,start+offset+5,start+9);
        }
        assert slow.offset<0 && slow.measured && slow.ppm>0;
        assert Sync.schedule(800,2500)==3300 && Sync.schedule(0,-1)==2000;
        assert Sync.speed(-6)==1 && Sync.speed(31)>1 && Sync.speed(-31)<1;
        assert Sync.seek(-200) && !Sync.seek(80);
        assert Sync.ready(true,true,0) && !Sync.ready(true,true,1) && !Sync.ready(true,false,0);
        assert Sync.retry(0)==500 && Sync.retry(2)==2000 && Sync.retry(20)==12000;
        assert Sync.fits(5,10,15) && !Sync.fits(5,11,15) && !Sync.fits(0,10,Sync.LIMIT+1);
        System.out.println("PASS clock, delay, conversion, scheduling, correction, readiness, retry and bounds");
        for(int attempt=0;attempt<2;attempt++) {
            try(PipedInputStream a=new PipedInputStream(100000); PipedInputStream b=new PipedInputStream(100000);
                PipedOutputStream toB=new PipedOutputStream(b); PipedOutputStream toA=new PipedOutputStream(a)) {
                Wire sender=new Wire(a,toB,"test");
                Wire receiver=new Wire(b,toA,"test");
                sender.handshake(); receiver.handshake();
                for(int i=0;i<30;i++) {
                    String message="{\"type\":\"DATA\",\"data\":\""+i+"♬"+"x".repeat(44000)+"\"}";
                    sender.send(message);
                    assert message.equals(receiver.read());
                }
                receiver.send("BUFFER_READY");
                assert sender.read().equals("BUFFER_READY");
            }
        }
        System.out.println("PASS encrypted in-memory duplex frames and session recreation");
        if(args.length==0) return;
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
            for(int attempt=0;attempt<2;attempt++) {
                try(Socket a=new Socket(server.getInetAddress(),server.getLocalPort()); Socket b=server.accept()) {
                    a.setSoTimeout(3000); b.setSoTimeout(3000);
                    Wire sender=new Wire(a.getInputStream(), a.getOutputStream(),"test");
                    Wire receiver=new Wire(b.getInputStream(), b.getOutputStream(),"test");
                    sender.handshake(); receiver.handshake();
                    String msg="{\"type\":\"JOIN\",\"name\":\"Friends ♫\"}";
                    sender.send(msg);
                    assert msg.equals(receiver.read());
                    for(int i=0;i<16;i++) {
                        String chunk=i+"x".repeat(44000);
                        CompletableFuture<String> read=CompletableFuture.supplyAsync(()->{
                            try{return receiver.read();}catch(Exception e){throw new RuntimeException(e);}
                        });
                        sender.send(chunk);
                        assert chunk.equals(read.get(4,TimeUnit.SECONDS));
                    }
                    receiver.send("BUFFER_READY");
                    assert sender.read().equals("BUFFER_READY");
                }
            }
        }
        System.out.println("PASS encrypted loopback messages, chunks, disconnect and second connection");
    }
}
