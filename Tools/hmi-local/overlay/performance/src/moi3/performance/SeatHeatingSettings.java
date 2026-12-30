package moi3.performance;

/** Rows of the Seat heating page. Values come from snapshots; showing the page only reads the vehicle. */
final class SeatHeatingSettings {
    static final int TAP=620,HOLD=621,HOLD_TIME=622,AUTOMATIC=623,LIMIT=624,LEVEL=625,PASSENGER=626;
    static final int OUTSIDE=627,SEATS=628,LAST_START=629;
    private SeatHeatingSettings(){}

    static int[] kinds(){return new int[]{TAP,HOLD,HOLD_TIME,AUTOMATIC,LIMIT,LEVEL,PASSENGER,OUTSIDE,SEATS,LAST_START};}
    static boolean owns(int kind){return kind>=TAP&&kind<=LAST_START;}
    static boolean information(int kind){return kind>=OUTSIDE&&kind<=LAST_START;}
    static boolean isBoolean(int kind){return kind==TAP||kind==HOLD||kind==AUTOMATIC;}
    static boolean available(){return !SeatHeating.unsupported();}

    /** Choices that depend on a switched-off feature stay visible but cannot be changed. */
    static boolean enabled(int kind){
        if(!SeatHeating.loaded())return false;
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return now.hold;
        return kind!=LIMIT&&kind!=LEVEL&&kind!=PASSENGER||now.automatic;
    }
    static String label(int kind){
        switch(kind){
            case TAP:return TileText.text("seat.tap");
            case HOLD:return TileText.text("seat.hold");
            case HOLD_TIME:return TileText.text("seat.holdTime");
            case AUTOMATIC:return TileText.text("seat.automatic");
            case LIMIT:return TileText.text("seat.limit");
            case LEVEL:return TileText.text("seat.level");
            case PASSENGER:return TileText.text("seat.passenger");
            case OUTSIDE:return TileText.format("seat.outside",outside());
            case SEATS:return seats();
            default:return TileText.format("seat.lastStart",lastStart());
        }
    }
    static boolean checked(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        return kind==TAP?now.tap:kind==HOLD?now.hold:now.automatic;
    }
    static void toggle(int kind){
        if(!enabled(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==TAP?now.withTap(!now.tap):kind==HOLD?now.withHold(!now.hold):now.withAutomatic(!now.automatic));
    }
    static int count(int kind){
        return kind==HOLD_TIME?SeatHeatingPreferences.HOLD_MILLIS.length:kind==LIMIT?SeatHeatingPreferences.LIMITS.length:3;
    }
    static int selected(int kind){
        SeatHeatingPreferences now=SeatHeating.preferences();
        if(kind==HOLD_TIME)return SeatHeatingPreferences.index(SeatHeatingPreferences.HOLD_MILLIS,now.holdMillis);
        if(kind==PASSENGER)return now.passenger;
        return kind==LIMIT?SeatHeatingPreferences.index(SeatHeatingPreferences.LIMITS,now.limit):now.level-1;
    }
    static String option(int kind,int index){
        if(kind==HOLD_TIME)return TileText.format("scope.duration",SeatHeatingPreferences.HOLD_MILLIS[index]/1000.0);
        if(kind==PASSENGER)return TileText.text(PASSENGER_OPTIONS[index]);
        return kind==LIMIT?TileText.format("seat.degrees",SeatHeatingPreferences.LIMITS[index]):String.valueOf(index+1);
    }
    static void select(int kind,int index){
        if(!enabled(kind)||index<0||index>=count(kind))return;
        SeatHeatingPreferences now=SeatHeating.preferences();
        SeatHeating.change(kind==HOLD_TIME?now.withHoldMillis(SeatHeatingPreferences.HOLD_MILLIS[index]):
                kind==LIMIT?now.withLimit(SeatHeatingPreferences.LIMITS[index]):
                kind==PASSENGER?now.withPassenger(index):now.withLevel(index+1));
    }

    private static final String[] PASSENGER_OPTIONS={"seat.passenger.never","seat.passenger.always","seat.passenger.belted"};

    private static String outside(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return state==null||Double.isNaN(state.temp)?TileText.text("seat.unknown"):
            TileText.format("seat.degrees",SeatHeatingAutomatic.rounded(state.temp));
    }
    private static String seats(){
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return TileText.format("seat.seats",level(state==null?null:state.driver),level(state==null?null:state.passenger)+belt(state));
    }
    /** Shown with "when belted", so the page tells whether this vehicle reports the belt at all. */
    private static String belt(SeatHeatingAutomatic state){
        if(state==null||SeatHeating.preferences().passenger!=SeatHeatingPreferences.PASSENGER_BELTED)return "";
        return ", "+TileText.text(state.belt==1?"seat.belted":state.belt==0?"seat.result.notBelted":"seat.result.noBelt");
    }
    private static String level(SeatHeatingService.Seat seat){
        if(seat==null||!seat.known)return TileText.text("seat.unknown");
        return seat.on?TileText.format("seat.levelValue",seat.level):TileText.text("common.off");
    }
    private static String lastStart(){
        if(!SeatHeating.preferences().automatic)return TileText.text("common.off");
        SeatHeatingAutomatic state=SeatHeating.automatic();
        return text(state==null?new SeatHeatingAutomatic.Outcome("seat.result.waiting",null):state.result);
    }
    private static String text(SeatHeatingAutomatic.Outcome outcome){
        if(outcome.driver!=null&&outcome.passenger!=null)
            return TileText.format("seat.seats",text(outcome.driver),text(outcome.passenger));
        if(outcome.driver!=null)return text(outcome.driver);
        return outcome.value==null?TileText.text(outcome.key):TileText.format(outcome.key,outcome.value);
    }
}
