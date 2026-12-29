package com.syncwave.app;

import java.util.*;

public final class Sync {
    // All times in milliseconds. Offset = host - local.
    private static final class Sample {
        final long at, delay, offset;
        Sample(long at, long delay, long offset) {
            this.at=at; this.delay=delay; this.offset=offset;
        }
    }
    private final List<Sample> samples = new ArrayList<>();
    public long offset, rtt, jitter;
    public double ppm;
    public boolean measured;
    private long anchor, baseline;

    public boolean add(long a,long b,long c,long d) {
        long delay=(d-a)-(c-b);
        if (d<a || c<b || delay<0 || delay>1000) return false;
        samples.add(new Sample(d,delay,((b-a)+(c-d))/2));
        if(samples.size()>16) samples.remove(0);
        List<Sample> best=new ArrayList<>(samples);
        best.sort(Comparator.comparingLong(s->s.delay));
        int n=(best.size()+1)/2;
        long total=0, sum=0, spread=0;
        for(int i=0;i<n;i++) {
            total+=best.get(i).offset;
            sum+=best.get(i).delay;
        }
        offset=total/n;
        rtt=sum/n;
        for(int i=0;i<n;i++) spread+=Math.abs(best.get(i).delay-rtt);
        jitter=spread/n;
        if(samples.size()==1) {anchor=d; baseline=offset;}
        if(d-anchor>=30000) {
            ppm=(offset-baseline)*1e6/(d-anchor);
            measured=true;
            baseline=offset; anchor=d;
        }
        return samples.size()>=5;
    }
    public long local(long host,int advance) {return host-offset-advance;}
    public static long schedule(long now,int lead) {return now+Math.max(2000,Math.min(5000,lead));}
    public static float speed(long late) {
        if(Math.abs(late)<10) return 1f;
        return 1f+Math.max(-0.02f,Math.min(0.02f,late/3000f));
    }
    public static boolean seek(long late) {return Math.abs(late)>140;}
    public static boolean ready(boolean prepared,boolean connected,int missing) {
        return prepared && connected && missing==0;
    }
    public static long retry(int failures) {return Math.min(12000L,500L << Math.min(5,failures));}
    public static final int LIMIT=128*1024*1024;
    public static boolean fits(long used,long next,long size) {
        return size>0 && size<=LIMIT && used>=0 && next>0 && next<=32768 && used<=size-next;
    }
}
