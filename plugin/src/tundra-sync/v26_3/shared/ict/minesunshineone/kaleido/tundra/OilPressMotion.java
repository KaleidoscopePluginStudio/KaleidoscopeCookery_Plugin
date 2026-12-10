package ict.minesunshineone.kaleido.tundra;

import java.nio.ByteBuffer;
import java.util.UUID;

/** Original Grilling press fractions, with a bounded transient cue for the projected actor. */
public final class OilPressMotion {
    public static final int DURATION_TICKS=9, IMPACT_TICKS=6, WIRE_BYTES=28;
    public static final String CHANNEL="oil_press_strike/v2";
    private OilPressMotion() { }

    public record Strike(int entityId, UUID uuid, int sequence, int toolId) {
        public static Strike read(byte[] data) {
            if(data==null || data.length!=WIRE_BYTES)return null;
            var packet=ByteBuffer.wrap(data);
            int actor=packet.getInt();var id=new UUID(packet.getLong(),packet.getLong());int sequence=packet.getInt();int tool=packet.getInt();
            return actor<=0||sequence<0||tool< -1?null:new Strike(actor,id,sequence,tool);
        }
    }
    public static final class Clock {
        private int latest=-1,start;
        public boolean accept(int sequence,int localTick){
            if(sequence<=latest)return false;
            latest=sequence;start=localTick;return true;
        }
        public float fraction(int tick,float partial){
            float elapsed=(long)tick-start+partial;
            return latest<0||elapsed<0||elapsed>=DURATION_TICKS?-1:elapsed/DURATION_TICKS;
        }
    }
    private static float unit(float t){return Math.clamp(t,0F,1F);}
    public static float slam(float time) {
        float t=unit(time/(IMPACT_TICKS/(float)DURATION_TICKS));return t*t*t;
    }
    public static float recovery(float time) {
        float contact=IMPACT_TICKS/(float)DURATION_TICKS;
        float t=unit((time-contact)/(1F-contact));return t*t*(3F-2F*t);
    }
    private static float lerp(float f,float a,float b){return a+f*(b-a);}
    public static float arm(float time,float originalRightArm){return lerp(recovery(time),lerp(slam(time),-2.85F,-.72F),originalRightArm);}
    public record ToolPose(float x,float y,float z,float xRot,float scale) { }
    public static ToolPose firstPerson(float time){
        float hit=slam(time),recover=recovery(time);
        return new ToolPose(lerp(recover,0,.48F),lerp(recover,-1.08F+.82F*hit,-.52F),lerp(recover,-.48F-.48F*hit,-.72F),
                lerp(recover,-72F+108F*hit,0),lerp(recover,1.35F,1));
    }
    public static ToolPose thirdPerson(float time,boolean right){
        float hit=slam(time),recover=recovery(time);
        return new ToolPose(lerp(recover,0,(right?-1F:1F)*.34F),lerp(recover,-.72F+1.18F*hit,.54F),lerp(recover,-.12F-.42F*hit,-.12F),
                lerp(recover,8F+82F*hit,0),lerp(recover,1.35F,1));
    }
}
