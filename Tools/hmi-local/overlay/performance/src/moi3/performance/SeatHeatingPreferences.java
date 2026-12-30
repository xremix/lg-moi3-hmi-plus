package moi3.performance;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;

/** Immutable seat heating choices. Everything defaults to the factory behaviour. Files are read and written by the worker only. */
final class SeatHeatingPreferences {
    static final int PASSENGER_NEVER=0,PASSENGER_ALWAYS=1,PASSENGER_BELTED=2;
    static final int[] HOLD_MILLIS={400,600,800,1000};
    static final int[] LIMITS={-5,0,3,5,8,10,12,15};
    static final SeatHeatingPreferences DEFAULT=new SeatHeatingPreferences(false,false,600,false,5,2,PASSENGER_NEVER);

    final boolean tap,hold,automatic;
    final int holdMillis,limit,level,passenger;

    SeatHeatingPreferences(boolean tap,boolean hold,int holdMillis,boolean automatic,int limit,int level,int passenger){
        this.tap=tap;this.hold=hold;this.holdMillis=nearest(HOLD_MILLIS,holdMillis);
        this.automatic=automatic;this.limit=nearest(LIMITS,limit);this.level=Math.max(1,Math.min(3,level));this.passenger=passenger<PASSENGER_NEVER||passenger>PASSENGER_BELTED?PASSENGER_NEVER:passenger;
    }
    SeatHeatingPreferences withTap(boolean value){return new SeatHeatingPreferences(value,hold,holdMillis,automatic,limit,level,passenger);}
    SeatHeatingPreferences withHold(boolean value){return new SeatHeatingPreferences(tap,value,holdMillis,automatic,limit,level,passenger);}
    SeatHeatingPreferences withHoldMillis(int value){return new SeatHeatingPreferences(tap,hold,value,automatic,limit,level,passenger);}
    SeatHeatingPreferences withAutomatic(boolean value){return new SeatHeatingPreferences(tap,hold,holdMillis,value,limit,level,passenger);}
    SeatHeatingPreferences withLimit(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,value,level,passenger);}
    SeatHeatingPreferences withLevel(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,value,passenger);}
    SeatHeatingPreferences withPassenger(int value){return new SeatHeatingPreferences(tap,hold,holdMillis,automatic,limit,level,value);}

    static int index(int[] values,int value){
        for(int i=0;i<values.length;i++)if(values[i]==value)return i;
        return 0;
    }
    private static int nearest(int[] values,int value){
        int best=values[0];
        for(int candidate:values)if(Math.abs((long)candidate-value)<Math.abs((long)best-value))best=candidate;
        return best;
    }

    static Path file(){
        String explicit=System.getProperty("moi3.seatheating.settings.file","");
        if(!explicit.isEmpty())return Paths.get(explicit);
        return Boolean.getBoolean("moi3.oncar")?Paths.get("/vw/moi3-hmi-trial/seat-heating.properties"):
            Paths.get(System.getProperty("moi3.local.root","")+"/tmp/seat-heating.properties");
    }
    @Override public String toString(){
        return "tap="+tap+"\nhold="+hold+"\nholdMillis="+holdMillis+"\nautomatic="+automatic+"\nlimit="+limit+"\nlevel="+level+"\npassenger="+PASSENGER_VALUES[passenger]+"\n";
    }
    /** A missing or unreadable file means factory behaviour. */
    static SeatHeatingPreferences load(Path file){
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return DEFAULT;
        try{
            if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>1024)throw new IOException("Invalid preference file");
            Properties p=new Properties();
            p.load(new StringReader(new String(Files.readAllBytes(file),StandardCharsets.US_ASCII)));
            return new SeatHeatingPreferences(flag(p,"tap"),flag(p,"hold"),number(p,"holdMillis",DEFAULT.holdMillis),
                    flag(p,"automatic"),number(p,"limit",DEFAULT.limit),number(p,"level",DEFAULT.level),passenger(p));
        }catch(IOException|IllegalArgumentException problem){
            System.err.println("[SEAT HEATING] Preferences not loaded, factory behaviour kept: "+problem);
            return DEFAULT;
        }
    }
    /** "false" and "true" are the values of the former on/off switch. */
    private static final String[] PASSENGER_VALUES={"false","true","belted"};
    private static int passenger(Properties p){
        String value=p.getProperty("passenger","").trim();
        for(int i=0;i<PASSENGER_VALUES.length;i++)if(PASSENGER_VALUES[i].equals(value))return i;
        return PASSENGER_NEVER;
    }
    private static boolean flag(Properties p,String key){return "true".equals(p.getProperty(key,"").trim());}
    private static int number(Properties p,String key,int fallback){
        String value=p.getProperty(key);
        return value==null?fallback:Integer.parseInt(value.trim());
    }
    void save(Path file){write(file,toString());}

    /** Atomic and durable, so a power cut leaves either the old or the new file. */
    static void write(Path file,String text){
        Path temporary=null;
        try{
            Path parent=file.toAbsolutePath().getParent();Files.createDirectories(parent);
            if(Files.isSymbolicLink(file))throw new IOException("Symbolic preference file");
            temporary=Files.createTempFile(parent,".seat-heating-",".tmp");
            try(FileOutputStream out=new FileOutputStream(temporary.toFile())){
                out.write(text.getBytes(StandardCharsets.US_ASCII));out.getFD().sync();
            }
            Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }catch(IOException problem){System.err.println("[SEAT HEATING] "+file.getFileName()+" not saved: "+problem);}
        finally{if(temporary!=null)try{Files.deleteIfExists(temporary);}catch(IOException ignored){}}
    }
}
