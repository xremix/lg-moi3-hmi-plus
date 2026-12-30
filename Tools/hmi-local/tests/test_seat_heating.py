from pathlib import Path
import shutil,subprocess,tempfile,unittest
SRC=Path(__file__).resolve().parents[1]/'overlay/performance/src/moi3/performance'
@unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
class SeatHeatingTest(unittest.TestCase):
 def test_preferences_support_and_automatic_with_a_fake_vehicle(self):
  with tempfile.TemporaryDirectory() as t:
   p=Path(t);h=p/'SeatHeatingProof.java';data=p/'data';data.mkdir()
   h.write_text(r'''package moi3.performance;
import java.nio.file.*;
import java.util.*;

/** Drives SeatHeatingAutomatic.step() against a fake vehicle service. */
public final class SeatHeatingProof {
    static int fails, oks;

    static class Car implements SeatHeatingService.Http, SeatHeatingAutomatic.Host {
        String key = "[\"keyContact\",\"ignition\"]";
        Double temp = 2.0; String tempUnit = "C", tempRestr;
        String[] sp = {"off", "off"}; Integer[] lv = {1, 1}; String[] restr = {null, null};
        boolean down, deaf; int postCode = 200; Runnable beforeSingleRead;
        long mark; List<String> posts = new ArrayList<>(), logs = new ArrayList<>();
        long mono = 1000, wall = 1798000000000L;
        SeatHeatingAutomatic e = new SeatHeatingAutomatic(new SeatHeatingService(this), this);
        SeatHeatingPreferences c = cfg(true, 5, 2, false);

        String vc(int i) {
            return "{\"id\":\"lv" + i + "\"," + (lv[i] == null ? "" : "\"currentValue\":" + lv[i] + ",") + (sp[i] == null ? "" : "\"specialState\":\"" + sp[i] + "\",")
                    + (restr[i] == null ? "" : "\"restrictionReason\":{\"id\":\"x\",\"name\":\"" + restr[i] + "\"},") + "\"minValue\":0.0,\"maxValue\":3.0,\"resolution\":1}";
        }
        public int call(String m, String p, String body, StringBuilder out) {
            if (down) { out.append("refused"); return -1; }
            if (m.equals("POST")) {
                posts.add(p.substring(p.lastIndexOf('/') + 1) + body);
                if (postCode == 200 && !deaf) { int i = p.endsWith("0") ? 0 : 1; sp[i] = "on"; lv[i] = body.charAt(16) - '0'; }
                return postCode;
            }
            String d;
            if (p.startsWith("/vehicleinformation/vehicleData")) d = "[{\"id\":\"v\"" + (key == null ? "" : ",\"keyState\":" + key) + "}]";
            else if (p.startsWith("/vehicleinformation/environments")) d = "[{\"id\":\"e\",\"outsideTemperature\":{\"id\":\"t\",\"uri\":\"/vehicleinformation/valueIndications/t\"}}]";
            else if (p.startsWith("/vehicleinformation/valueIndications/t")) d = "{\"id\":\"t\"," + (temp == null ? "" : "\"currentValue\":" + temp + ",") + (tempRestr == null ? "" : "\"restrictionReason\":{\"name\":\"" + tempRestr + "\"},") + "\"unitTemperature\":\"" + tempUnit + "\"}";
            else if (p.startsWith("/hvac/rows")) d = "[{\"id\":\"r2\",\"location\":\"rearRow\"},{\"id\":\"r1\",\"location\":\"frontRow\"}]";
            else if (p.startsWith("/hvac/zones")) d = "[{\"id\":\"z9\",\"location\":\"leftSide\",\"memberOfRow\":{\"id\":\"r2\"},\"seatClimatisationSetup\":{\"id\":\"rear\"}},"
                    + "{\"id\":\"z0\",\"location\":\"leftSide\",\"memberOfRow\":{\"id\":\"r1\"},\"seatClimatisationSetup\":{\"id\":\"s0\"}},{\"id\":\"z1\",\"location\":\"rightSide\",\"memberOfRow\":{\"id\":\"r1\"},\"seatClimatisationSetup\":{\"id\":\"s1\"}}]";
            else if (p.startsWith("/hvac/seats/s")) { int i = p.charAt(13) - '0'; d = "{\"id\":\"s" + i + "\",\"seatHeatingLevel\":" + vc(i) + "}"; }
            else if (p.startsWith("/hvac/valueControls/lv")) { if (beforeSingleRead != null) { beforeSingleRead.run(); beforeSingleRead = null; } d = vc(p.charAt(22) - '0'); }
            else if (belt >= 0 && p.startsWith("/seating/seats")) d = "[{\"id\":\"b0\",\"name\":\"row1Left\",\"location\":\"left\",\"seatbeltBuckleState\":{\"id\":\"si0\",\"uri\":\"/seating/switchIndications/si0\"}},"
                    + "{\"id\":\"b2\",\"name\":\"row2Right\",\"location\":\"right\",\"seatbeltBuckleState\":{\"id\":\"si0\",\"uri\":\"/seating/switchIndications/si0\"}},"
                    + "{\"id\":\"b1\",\"name\":\"row1Right\",\"location\":\"right\",\"seatbeltBuckleState\":{\"id\":\"si1\",\"uri\":\"/seating/switchIndications/si1\"}}]";
            // the other buckles always say the opposite, so reading the wrong seat fails the checks
            else if (p.startsWith("/seating/switchIndications/si")) { boolean locked = p.endsWith("1") == (belt == 1);
                d = "{\"id\":\"si\"," + (beltRestr == null ? "" : "\"restrictionReason\":{\"name\":\"" + beltRestr + "\"},") + "\"switchValue\":\"" + (belt == 2 ? "notAvailable" : locked ? "locked" : "unlocked") + "\"}"; }
            else { out.append("404 " + p); return 404; }
            out.append("{\"status\":\"ok\",\"data\":").append(d).append("}");
            return 200;
        }
        public void log(String s) { logs.add(s); }
        public void mark(long w) { mark = w; }
        public long mark() { return mark; }
        int known = -1;
        public int ignition() { return known; }
        int belt = -1; String beltRestr;
        Car run(long ms) {
            long end = mono + ms;
            while (mono < end) { long p = e.step(c, mono, wall); p = Math.min(p, end - mono); mono += p; wall += p; }
            return this;
        }
        void restart() { e = new SeatHeatingAutomatic(new SeatHeatingService(this), this); }
        void drive(boolean on) { key = on ? "[\"ignition\"]" : "[]"; }
    }

    static void is(String what, Object got, Object want) {
        if (String.valueOf(got).equals(String.valueOf(want))) oks++;
        else { fails++; System.out.println("FAIL " + what + ": got " + got + " want " + want); }
    }
    static final String L2 = "[lv0{\"currentValue\":2,\"specialState\":\"on\"}]";

    static SeatHeatingPreferences cfg(boolean on, int limit, int level, boolean passenger) {
        return SeatHeatingPreferences.DEFAULT.withAutomatic(on).withLimit(limit).withLevel(level).withPassenger(passenger ? SeatHeatingPreferences.PASSENGER_ALWAYS : SeatHeatingPreferences.PASSENGER_NEVER);
    }

    static void preferences(Path dir) throws Exception {
        Path file = dir.resolve("seat-heating.properties");
        SeatHeatingPreferences d = SeatHeatingPreferences.load(file);
        is("factory behaviour without a file", d, SeatHeatingPreferences.DEFAULT);
        is("everything off by default", d.tap || d.hold || d.automatic || d.passenger != 0, false);
        SeatHeatingPreferences all = new SeatHeatingPreferences(true, true, 800, true, -5, 3, SeatHeatingPreferences.PASSENGER_BELTED);
        all.save(file);
        is("saved and loaded", SeatHeatingPreferences.load(file), all);
        Files.write(file, "tap=true\nlimit=7\nlevel=9\nholdMillis=1\n".getBytes("US-ASCII"));
        is("values outside the choices", SeatHeatingPreferences.load(file), new SeatHeatingPreferences(true, false, 400, false, 8, 3, 0));
        Files.write(file, "passenger=true\n".getBytes("US-ASCII"));
        is("former on switch", SeatHeatingPreferences.load(file).passenger, SeatHeatingPreferences.PASSENGER_ALWAYS);
        Files.write(file, "tap=true\nlimit=cold\n".getBytes("US-ASCII"));
        is("broken file", SeatHeatingPreferences.load(file), SeatHeatingPreferences.DEFAULT);
        try (java.util.stream.Stream<Path> left = Files.list(dir)) { is("no temporary files left", left.count(), 1L); }
    }

    static void support() {
        Car k = new Car(); SeatHeatingService s = new SeatHeatingService(k); s.seats(); is("heated seats", s.unsupported, false);
        k = new Car() { public int call(String m, String p, String body, StringBuilder out) {
            int code = super.call(m, p, body, out);
            if (p.startsWith("/hvac/seats/s")) { out.setLength(0); out.append("{\"status\":\"ok\",\"data\":{\"id\":\"s\"}}"); }
            return code;
        } };
        s = new SeatHeatingService(k); s.seats(); is("both seats without heating", s.unsupported, true);
        k = new Car(); k.down = true; s = new SeatHeatingService(k); s.seats(); is("no service is not no heating", s.unsupported, false);
    }

    public static void main(String[] a) throws Exception {
        preferences(Paths.get(a[0]));
        support();
        Car k = new Car(); k.run(20000);
        is("cold: driver level 2, factory request", k.posts, L2); is("result text", k.e.result, "driver seat.result.on 2");
        k.sp[0] = "off"; k.run(3600000); is("driver switches off: stays off", k.posts.size(), 1);
        k.drive(false); k.run(120000); k.drive(true); k.run(60000); is("next start: again", k.posts.size(), 2);
        k.drive(false); k.run(29000); k.sp[0] = "off"; k.drive(true); k.run(20000);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.drive(false); k.run(5000); k.drive(true); k.run(600000); is("short key drop: same start", k.posts.size(), 1);
        k = new Car(); k.c = SeatHeatingPreferences.DEFAULT; k.run(600000); is("default off: nothing", k.posts, "[]");
        k.c = cfg(true, 5, 3, true); k.run(60000); is("switched on while driving, both seats", k.posts, "[lv0{\"currentValue\":3,\"specialState\":\"on\"}, lv1{\"currentValue\":3,\"specialState\":\"on\"}]");
        k = new Car(); k.temp = 5.0; k.run(60000); is("exactly the limit counts", k.posts.size(), 1);
        k = new Car(); k.temp = 5.5; k.run(60000); is("too warm", k.posts + "" + k.e.result, "[]seat.result.warm 5.5");
        k.temp = -3.0; k.run(600000); is("gets colder on the way: nothing", k.posts, "[]");
        k = new Car(); k.temp = -0.5; k.run(60000); is("below zero", k.posts, L2);
        k = new Car(); k.temp = 41.0; k.tempUnit = "F"; k.run(60000); is("fahrenheit 41 = 5 C", k.posts.size(), 1);
        k = new Car(); k.temp = 45.0; k.tempUnit = "F"; k.run(60000); is("fahrenheit 45 = 7 C", k.posts.size(), 0);
        k = new Car(); k.temp = null; k.run(900000); is("no temperature: nothing", k.posts + "" + k.e.result, "[]seat.result.noTemperature");
        k = new Car(); k.tempRestr = "ERROR"; k.run(900000); is("temperature with error: nothing", k.posts, "[]");
        k = new Car(); k.temp = null; k.run(60000); k.temp = 1.0; k.run(20000); is("temperature arrives after 1 min", k.posts.size(), 1);
        k = new Car(); k.temp = -40.0; k.run(5000); k.temp = 12.0; k.run(60000); is("start value jumps: not used", k.posts, "[]");
        k = new Car(); k.sp[0] = "on"; k.lv[0] = 1; k.run(60000); is("already on level 1: untouched", k.posts + "" + k.e.result, "[]driver seat.result.kept 1");
        k = new Car(); k.temp = null; k.run(20000); k.sp[0] = "on"; k.lv[0] = 3; k.run(10000); k.sp[0] = "off"; k.temp = 0.0; k.run(60000); is("driver on+off before we decide: untouched", k.posts, "[]");
        final Car q = new Car(); q.beforeSingleRead = () -> { q.sp[0] = "on"; q.lv[0] = 3; }; q.run(60000); is("press in the last moment wins", q.posts, "[]");
        k = new Car(); k.sp[0] = null; k.lv[0] = null; k.run(900000); is("state not readable: nothing", k.posts + "" + k.e.result, "[]driver seat.unknown");
        k = new Car(); k.sp[0] = "auto"; k.run(900000); is("unknown special state: nothing", k.posts, "[]");
        k = new Car(); k.restr[0] = "ENGINE"; k.run(60000); is("locked until engine runs", k.posts, "[]"); k.restr[0] = null; k.run(20000); is("then on", k.posts, L2);
        k = new Car(); k.restr[0] = "ENGINE"; k.run(900000); k.restr[0] = null; k.run(60000); is("locked for 5 min: given up", k.posts, "[]");
        k = new Car(); k.postCode = 403; k.run(900000); is("refused: one try only", k.posts.size() + "" + k.e.result, "1driver vehicle.status.rejected");
        k = new Car(); k.down = true; k.run(900000); is("service down: nothing", k.posts, "[]"); k.down = false; k.run(90000); is("service back", k.posts, L2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.restart(); k.run(600000); is("HMI restart in the same drive: nothing", k.posts.size(), 1);
        k = new Car(); k.run(3600000); k.sp[0] = "off"; k.wall += 60000; k.restart(); k.run(60000); is("HMI restart after 1 h drive: nothing", k.posts.size(), 1);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 8 * 3600000L; k.restart(); k.run(60000); is("radio boot next morning: again", k.posts.size(), 2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 8 * 3600000L; k.run(60000); is("radio slept, no off seen: again", k.posts.size(), 2);
        k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += 600L * 86400000L; k.run(600000); is("clock set by GPS: nothing", k.posts.size(), 1);
        Car z = new Car(); z.run(60000); z.sp[0] = "off"; SeatHeatingPreferences on = z.c; z.c = SeatHeatingPreferences.DEFAULT; z.e.step(z.c, z.mono, z.wall); z.c = on; z.run(600000); is("off/on in the menu in one drive: nothing", z.posts.size(), 1);
        k = new Car(); k.key = null; k.run(60000); is("no key state, seats free = ignition on", k.posts, L2);
        k = new Car(); k.key = null; k.restr[0] = k.restr[1] = "KL15"; k.run(600000); is("no key state, KL15 lock = off", k.posts, "[]");
        k = new Car(); k.sp[0] = null; k.lv[0] = 0; k.run(60000); is("old style level 0 without special state", k.posts, L2);
        k = new Car(); k.deaf = true; k.run(600000); is("accepted but not taken: said, not repeated", k.posts.size() + "" + k.e.result, "1driver seat.result.offAgain");
        k = new Car(); k.run(60000); is("read back logged", k.logs.contains("left seat read back: level 2 range 0..3"), true);
        k = new Car(); k.e.look(); is("look changes nothing", "" + k.posts + k.e.driver.on + k.e.passenger.on + k.e.temp, "[]falsefalse2.0");
        k = new Car(); k.known = 0; k.run(600000); is("HMI says ignition off: nothing", k.posts, "[]"); k.known = 1; k.key = null; k.run(60000); is("HMI says ignition on", k.posts, L2);
        for (long minutes : new long[] {-60, 60}) {
            k = new Car(); k.run(60000); k.sp[0] = "off"; k.wall += minutes * 60000; k.run(600000);
            is("clock change " + minutes + " min while driving: nothing", k.posts.size(), 1);
        }
        SeatHeatingPreferences belted = cfg(true, 5, 2, false).withPassenger(SeatHeatingPreferences.PASSENGER_BELTED);
        k = new Car(); k.c = belted; k.belt = 1; k.run(60000); is("belted: both seats", k.posts.size(), 2);
        k = new Car(); k.c = belted; k.belt = 0; k.run(60000); is("not belted yet: driver only", k.posts, L2);
        k.belt = 1; k.run(20000); is("buckled within the window", k.posts.size(), 2);
        k = new Car(); k.c = belted; k.belt = 0; k.run(900000); k.belt = 1; k.run(60000); is("buckled too late", k.posts, L2);
        is("says not belted", k.e.result, "driver seat.result.on 2, passenger seat.result.notBelted");
        k = new Car(); k.c = belted; k.run(900000); is("belt not readable: driver only", k.posts, L2);
        is("says not readable", k.e.result, "driver seat.result.on 2, passenger seat.result.noBelt");
        k = new Car(); k.c = belted; k.belt = 2; k.run(900000); is("unknown belt value: driver only", k.posts + "" + k.e.belt, L2 + "-1");
        k = new Car(); k.c = belted; k.belt = 1; k.beltRestr = "ERROR"; k.run(900000); is("belt with error: driver only", k.posts, L2);
        k = new Car(); k.c = belted; k.belt = 0; k.run(60000); k.c = cfg(true, 5, 2, false); k.belt = 1; k.run(60000); is("switched to never while waiting", k.posts, L2);
        k = new Car(); k.c = belted; k.belt = 0; k.run(60000); k.sp[1] = "on"; k.run(10000); k.sp[1] = "off"; k.belt = 1; k.run(60000); is("passenger on+off by hand while waiting: untouched", k.posts, L2);
        k = new Car(); k.belt = 1; k.e.look(); is("look reads the belt", k.e.belt, 1);
        k = new Car(); k.c = belted; k.belt = 0; k.run(60000); k.temp = 20.0; k.belt = 1; k.run(20000); is("warmer while waiting: still heated", k.posts.size(), 2);
        k = new Car(); k.c = belted; k.belt = 0; k.run(60000); k.sp[0] = "off"; k.restart(); k.run(600000); is("HMI restart while waiting: nothing again", k.posts.size(), 1);
        System.out.println("Seat heating checks ok=" + oks + " fail=" + fails);
        System.exit(fails == 0 ? 0 : 1);
    }
}
''',encoding='utf-8')
   files=['SeatHeatingPreferences.java','SeatHeatingJson.java','SeatHeatingService.java','SeatHeatingAutomatic.java']
   subprocess.run(['javac','--release','8','-encoding','UTF-8','-d',str(p),*[str(SRC/n) for n in files],str(h)],check=True)
   subprocess.run(['java','-Xverify:all','-cp',str(p),'moi3.performance.SeatHeatingProof',str(data)],check=True)
