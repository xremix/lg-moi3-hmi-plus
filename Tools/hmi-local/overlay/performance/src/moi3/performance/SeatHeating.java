package moi3.performance;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;

/**
 * Seat heating extras: tap and hold on the factory climate bar, and one automatic switch-on after a cold start.
 * The HMI event thread only reads snapshots. Files and vehicle requests stay on one low-priority worker.
 */
final class SeatHeating {
    /** First automatic vehicle request only after the busy part of the HMI start. */
    private static final long START_DELAY=20000L;
    private static final long LOOK_INTERVAL=10000L;
    private static final Object LOCK=new Object();
    private static volatile SeatHeatingPreferences preferences=SeatHeatingPreferences.DEFAULT;
    private static volatile boolean loaded;
    private static volatile int ignition=-1;
    private static volatile SeatHeatingAutomatic automatic;
    private static volatile SeatHeatingService service;
    private static boolean save,wake,look;
    private static long lastLook;
    private static boolean started,failed;
    private SeatHeating(){}

    static SeatHeatingPreferences preferences(){return preferences;}
    static boolean loaded(){return loaded;}
    static SeatHeatingAutomatic automatic(){return automatic;}
    /** Only true after the car itself has described its front seats without any heating level. */
    static boolean unsupported(){SeatHeatingService current=service;return current!=null&&current.unsupported;}

    static void tick(){
        if(failed)return;
        try{
            DrivingProfileMemory.State state=DrivingProfileSettings.feedback();
            ignition=state==null||!state.ignitionValid?-1:state.ignition?1:0;
            if(!started){
                started=true;
                Thread worker=new Thread(new Runnable(){public void run(){work();}},"HMI+ seat heating");
                worker.setDaemon(true);worker.setPriority(Thread.MIN_PRIORITY);worker.start();
            }
            SeatHeatingButtons.tick();
        }catch(RuntimeException|LinkageError failure){
            failed=true;System.err.println("[SEAT HEATING] Disabled: "+failure);
        }
    }
    static void change(SeatHeatingPreferences next){
        if(!loaded)return;
        preferences=next;
        synchronized(LOCK){save=true;wake=true;LOCK.notifyAll();}
    }
    /** While a settings page needs current vehicle values. */
    static void look(){
        long now=millis();
        synchronized(LOCK){
            if(lastLook!=0&&now-lastLook<LOOK_INTERVAL)return;
            lastLook=now;look=true;LOCK.notifyAll();
        }
    }

    private static void work(){
        try{
            Path file=SeatHeatingPreferences.file();
            preferences=SeatHeatingPreferences.load(file);loaded=true;
            service=new SeatHeatingService(new SeatHeatingService.Net());
            SeatHeatingAutomatic current=automatic=new SeatHeatingAutomatic(service,new Host(file.resolveSibling("seat-heating.drive")));
            long next=millis()+START_DELAY,first=next;
            boolean seen=false;
            for(;;){
                boolean write,read;
                synchronized(LOCK){
                    long wait;
                    while(!wake&&!look&&(wait=next-millis())>0)LOCK.wait(Math.min(wait,3600000L));
                    if(wake)next=Math.max(first,millis());
                    write=save;read=look;save=wake=look=false;
                }
                // One look after the start tells whether this vehicle has heated front seats at all.
                if(!seen&&millis()>=first)read=seen=true;
                try{
                    if(write)preferences.save(file);
                    if(read)current.look();
                    if(read&&preferences.passenger==SeatHeatingPreferences.PASSENGER_BELTED)probe();
                    if(millis()>=next){
                        long pause=current.step(preferences,millis(),System.currentTimeMillis());
                        next=pause==Long.MAX_VALUE?Long.MAX_VALUE:millis()+pause;
                    }
                }catch(RuntimeException failure){
                    System.err.println("[SEAT HEATING] Step failed: "+failure);
                    next=millis()+SeatHeatingAutomatic.POLL_BROKEN;
                }
            }
        }catch(InterruptedException done){
            // End of the HMI.
        }catch(RuntimeException|LinkageError failure){System.err.println("[SEAT HEATING] Worker ended: "+failure);}
    }
    private static String lastProbe="";
    /** Finding the belt signal: logs what the car offers, only when it differs from the last look. */
    private static void probe(){
        String found=service.beltProbe();
        if(!found.equals(lastProbe)){lastProbe=found;System.err.println("[SEAT HEATING] Belt probe: "+found);}
    }
    private static long millis(){return System.nanoTime()/1000000L;}

    private static final class Host implements SeatHeatingAutomatic.Host {
        /** Time of the last handled drive, so an HMI restart on the road does not switch again. */
        private final Path drive;
        Host(Path drive){this.drive=drive;}
        public int ignition(){return ignition;}
        /** No belt source has been verified on a car yet, so "when belted" never switches the seat on. */
        public int passengerBelt(){return -1;}
        public void log(String text){System.err.println("[SEAT HEATING] "+text);}
        public void mark(long wall){
            if(wall!=0){SeatHeatingPreferences.write(drive,wall+"\n");return;}
            try{Files.deleteIfExists(drive);}catch(IOException problem){log("Drive marker not removed: "+problem);}
        }
        public long mark(){
            try{
                if(!Files.isRegularFile(drive,LinkOption.NOFOLLOW_LINKS)||Files.size(drive)>64)return 0;
                return Long.parseLong(new String(Files.readAllBytes(drive),StandardCharsets.US_ASCII).trim());
            }catch(IOException|NumberFormatException problem){return 0;}
        }
    }
}
