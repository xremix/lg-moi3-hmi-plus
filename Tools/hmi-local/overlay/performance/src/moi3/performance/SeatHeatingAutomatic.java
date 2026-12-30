package moi3.performance;

/**
 * The decision, free of threads and clocks (tests drive step() directly).
 *
 * Once per ignition cycle: ignition on -> outside temperature seen twice and cold enough -> every chosen front seat whose
 * heating is certainly off gets the chosen level. A passenger seat set to "when belted" waits for the belt until the
 * window ends. Afterwards nothing is touched until the ignition was off again, so the
 * driver's own setting always wins. Anything unclear (no temperature, state not readable, seat locked) = do nothing.
 */
final class SeatHeatingAutomatic {
    /** What happened in this start: a translation key with its value, or one such pair per front seat. */
    static final class Outcome {
        final String key;
        final Object value;
        final Outcome driver, passenger;

        Outcome(String key, Object value) {
            this(key, value, null, null);
        }

        Outcome(String key, Object value, Outcome driver, Outcome passenger) {
            this.key = key;
            this.value = value;
            this.driver = driver;
            this.passenger = passenger;
        }

        public String toString() {
            return driver == null && passenger == null ? key + (value == null ? "" : " " + value)
                    : "driver " + driver + (passenger == null ? "" : ", passenger " + passenger);
        }
    }

    /** Everything the engine needs from outside. */
    interface Host {
        void log(String s);

        /** Survives an HMI restart: "this drive is done", 0 = cleared. */
        void mark(long wallMs);

        long mark();

        /** 1 ignition on, 0 off, -1 not known here (then the vehicle service is asked) */
        int ignition();
    }

    static final long POLL_WAIT = 10000L, POLL_CHECK = 5000L, POLL_DONE = 30000L, POLL_BROKEN = 60000L;
    /** give up this long after ignition on (or after switching the feature on) */
    static final long WINDOW = 5 * 60000L;
    /** an HMI restart within this time belongs to the same drive */
    static final long SAME_DRIVE = 12 * 60000L, MARK_EVERY = 5 * 60000L;
    /** a smaller jump of the wall clock is the clock or time zone being set while driving, not a sleeping radio */
    static final long CLOCK_SET = 3 * 3600000L;
    private static final int WAIT = 0, CHECK = 1, DONE = 2;

    private final SeatHeatingService rsi;
    private final Host host;
    private int phase = WAIT, offSeen, failures;
    private boolean firstStart = true, wasOn, cold;
    private long since, markedAt, lastMono, lastWall;
    private double lastTemp = Double.NaN;
    private final SeatHeatingService.Seat[] base = new SeatHeatingService.Seat[2];
    private final boolean[] settled = new boolean[2];
    /** seats switched in this start whose new state has not been read back yet */
    private final String[] verify = new String[2];
    private final Outcome[] did = new Outcome[2];
    private String lastProblem = "", lastLook = "";

    /** shown in the menu */
    volatile Outcome result = new Outcome("seat.result.waiting", null);
    volatile double temp = Double.NaN;
    volatile SeatHeatingService.Seat driver, passenger;
    /** front passenger belt as last read: 1 locked, 0 unlocked, -1 not readable */
    volatile int belt = -1;

    SeatHeatingAutomatic(SeatHeatingService rsi, Host host) {
        this.rsi = rsi;
        this.host = host;
    }

    /** One look at the car for the open settings page, changes nothing. */
    void look() {
        int ign = ignition();
        String p1 = rsi.problem;
        rsi.problem = "";
        double t = rsi.outside();
        temp = t;
        SeatHeatingService.Seat[] s = rsi.seats();
        driver = s[0];
        passenger = s[1];
        String p2 = rsi.problem;
        rsi.problem = "";
        belt = rsi.passengerBelt();
        String seen = "ignition=" + ign + " outside=" + t + " driver=" + s[0] + " passenger=" + s[1]
                + " passengerBelt=" + belt + (belt < 0 ? " (" + rsi.problem + ")" : "")
                + (rsi.factoryAuto ? " factory-automatic=yes" : "") + (p1.isEmpty() && p2.isEmpty() ? "" : " problem=" + p1 + " / " + p2);
        if (!seen.equals(lastLook)) {
            lastLook = seen;
            host.log(seen);
        }
    }

    /** Returns the pause until the next step in ms. mono = monotonic ms, wall = clock ms. */
    long step(SeatHeatingPreferences c, long mono, long wall) {
        if (!c.automatic) {
            wasOn = false;
            if (phase == CHECK) {
                phase = WAIT;
            }
            return Long.MAX_VALUE;
        }
        if (phase == DONE && slept(mono, wall)) {
            phase = WAIT;
            host.mark(0);
            host.log("time gap, taken as a new start");
        }
        lastMono = mono;
        lastWall = wall;
        if (!wasOn) {
            wasOn = true;
            if (phase == WAIT) {
                result = new Outcome("seat.result.waiting", null);
            }
        }
        int ign = ignition();
        if (ign < 0) {
            failures++;
            note(rsi.problem);
            if (failures == 6 && phase != DONE) {
                result = new Outcome("seat.result.noService", null);
            }
            if (phase == CHECK) {
                if (mono - since > WINDOW) {
                    finish(new Outcome("seat.result.noService", null), wall, mono);
                }
                return POLL_CHECK;
            }
            return failures < 6 ? POLL_WAIT : POLL_BROKEN;
        }
        failures = 0;
        if (ign == 0) {
            // two looks: a short drop while the engine is cranked is not a new start
            if (phase != WAIT && ++offSeen >= 2) {
                phase = WAIT;
                host.mark(0);
                host.log("ignition off, ready for the next start");
            }
            firstStart = false;
            return POLL_WAIT;
        }
        offSeen = 0;
        if (phase == WAIT) {
            boolean first = firstStart;
            firstStart = false;
            long age = wall - host.mark();
            if (first && age >= 0 && age < SAME_DRIVE) {
                host.log("ignition on, but this drive was already handled " + age / 1000 + " s ago (HMI restart)");
                finish(new Outcome("seat.result.done", null), wall, mono);
                return POLL_DONE;
            }
            phase = CHECK;
            since = mono;
            lastTemp = Double.NaN;
            cold = false;
            for (int i = 0; i < 2; i++) {
                base[i] = null;
                settled[i] = i == 1 && c.passenger == SeatHeatingPreferences.PASSENGER_NEVER;
                verify[i] = null;
                did[i] = null;
            }
            result = new Outcome("seat.result.checking", null);
            host.log("ignition on: limit " + c.limit + " °C, level " + c.level + ", passenger " + c.passenger);
        }
        if (phase == DONE) {
            confirm();
            if (mono - markedAt >= MARK_EVERY) {
                markedAt = mono;
                host.mark(wall);
            }
            return POLL_DONE;
        }
        return check(c, mono, wall);
    }

    /** No key state from the car: the climate unit itself locks the seats with the reason KL15 while the ignition is off. */
    private int ignition() {
        rsi.problem = "";
        int ign = host.ignition();
        if (ign >= 0) {
            return ign;
        }
        ign = rsi.ignition();
        if (ign < 0 && "no keyState".equals(rsi.problem)) {
            for (SeatHeatingService.Seat s : rsi.seats()) {
                if (s != null && s.restriction != null && s.restriction.contains("KL15")) {
                    return 0;
                }
                if (s != null && s.known && s.restriction == null) {
                    return 1;
                }
            }
        }
        return ign;
    }

    /**
     * The radio slept, or the automatic was off for a while, since the last step: "ignition off" may have been missed.
     * A jump of more than 30 days is the clock being set, not a pause.
     */
    private boolean slept(long mono, long wall) {
        long ran = mono - lastMono, jump = wall - lastWall - ran;
        return ran > SAME_DRIVE || jump > CLOCK_SET && jump < 30L * 86400000L;
    }

    private long check(SeatHeatingPreferences c, long mono, long wall) {
        boolean late = mono - since > WINDOW;
        confirm();
        if (c.passenger == SeatHeatingPreferences.PASSENGER_NEVER && !settled[1]) {
            settle(1, null);
        }
        // the seats first: the state right after the start is what "the driver changed something" is measured against
        SeatHeatingService.Seat[] s = rsi.seats();
        for (int i = 0; i < 2; i++) {
            if (settled[i] || s[i] == null || !s[i].known) {
                continue;
            }
            if (s[i].on) {
                settle(i, new Outcome("seat.result.kept", s[i].level));
            } else if (base[i] == null) {
                base[i] = s[i];
            }
        }
        if (settled[0] && settled[1]) {
            finish(new Outcome("seat.result.seats", null, did[0], did[1]), wall, mono);
            return POLL_DONE;
        }
        double t = rsi.outside();
        temp = t;
        double prev = lastTemp;
        lastTemp = t;
        // "cold" is decided once per start: a seat still waiting for its belt is not judged by a later temperature
        if (!cold && (Double.isNaN(t) || Double.isNaN(prev) || Math.abs(t - prev) > 2)) {
            if (Double.isNaN(t)) {
                note(rsi.problem);
            }
            if (late) {
                finish(new Outcome("seat.result.noTemperature", null), wall, mono);
                return POLL_DONE;
            }
            return POLL_CHECK;
        }
        if (!cold && t > c.limit) {
            finish(new Outcome("seat.result.warm", rounded(t)), wall, mono);
            return POLL_DONE;
        }
        cold = true;
        for (int i = 0; i < 2; i++) {
            if (settled[i]) {
                continue;
            }
            if (base[i] == null || s[i] == null || !s[i].known || s[i].restriction != null) {
                if (s[i] != null && s[i].restriction != null) {
                    note((i == 0 ? "left" : "right") + " seat restricted: " + s[i].restriction);
                } else if (s[i] == null || !s[i].known) {
                    note((i == 0 ? "left" : "right") + " seat not readable: " + s[i] + " " + rsi.problem);
                }
                if (late) {
                    settle(i, new Outcome(s[i] != null && s[i].restriction != null ? "seat.result.locked" : "seat.unknown", null));
                }
                continue;
            }
            if (i == 1 && c.passenger == SeatHeatingPreferences.PASSENGER_BELTED) {
                rsi.problem = "";
                belt = rsi.passengerBelt();
                if (belt < 0) {
                    note("passenger belt not readable: " + rsi.problem);
                }
                if (belt != 1) {
                    if (late) {
                        settle(i, new Outcome(belt == 0 ? "seat.result.notBelted" : "seat.result.noBelt", null));
                    }
                    continue;
                }
            }
            heat(i, s[i], c.level, t);
            // An HMI restart while the other seat still waits must not switch this one a second time.
            if (settled[i]) {
                host.mark(wall);
            }
        }
        if (settled[0] && settled[1]) {
            finish(new Outcome("seat.result.seats", null, did[0], did[1]), wall, mono);
            return verify[0] != null || verify[1] != null ? POLL_CHECK : POLL_DONE;
        }
        return POLL_CHECK;
    }

    /** One look a few seconds after switching: did the car take it? Only reported, never repeated (it may be the driver's hand). */
    private void confirm() {
        for (int i = 0; i < 2; i++) {
            if (verify[i] == null) {
                continue;
            }
            SeatHeatingService.Seat s = rsi.seat(verify[i]);
            verify[i] = null;
            host.log((i == 0 ? "left" : "right") + " seat read back: " + s);
            if (s != null && s.known && !s.on) {
                Outcome gone = new Outcome("seat.result.offAgain", null);
                if (phase == DONE) { // while a seat still waits, finish() builds the text from did[]
                    result = new Outcome("seat.result.seats", null, i == 0 ? gone : did[0], i == 1 ? gone : did[1]);
                }
                did[i] = gone;
            }
        }
    }

    /** One attempt per seat and start. The state is read again right before, so a press on the seat button in between wins. */
    private void heat(int i, SeatHeatingService.Seat seen, int level, double t) {
        SeatHeatingService.Seat now = rsi.seat(seen.id);
        if (now == null || !now.known || now.restriction != null) {
            return; // next round
        }
        if (now.on) {
            settle(i, new Outcome("seat.result.kept", now.level));
            return;
        }
        int lv = Math.max(Math.max(1, now.min), Math.min(now.max, level));
        int code = rsi.heat(now.id, lv);
        boolean ok = code >= 200 && code < 300;
        host.log((i == 0 ? "left" : "right") + " seat -> level " + lv + " at " + t + " °C (http " + code + ")" + (ok ? "" : " " + rsi.problem));
        verify[i] = ok ? now.id : null;
        settle(i, ok ? new Outcome("seat.result.on", lv) : new Outcome("vehicle.status.rejected", null));
    }

    private void settle(int i, Outcome what) {
        settled[i] = true;
        did[i] = what;
    }

    private void finish(Outcome text, long wall, long mono) {
        phase = DONE;
        offSeen = 0;
        markedAt = mono;
        host.mark(wall);
        result = text;
        host.log("done for this start: " + text);
    }

    private void note(String p) {
        if (p != null && !p.isEmpty() && !p.equals(lastProblem)) {
            lastProblem = p;
            host.log("waiting: " + p);
        }
    }

    /** One decimal; the translation formats it for the selected language. */
    static double rounded(double t) {
        return Math.round(t * 10) / 10.0;
    }
}
