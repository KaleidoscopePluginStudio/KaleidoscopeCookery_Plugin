package ict.minesunshineone.kaleido.tundra;

import net.minecraft.world.item.component.CustomData;
import java.util.UUID;

/** CE exposes its existing active-use token through PublicBukkitValues; no extra packet is necessary. */
public final class SkewerClockMarker {
    private SkewerClockMarker(){ }
    public static String alternate(CustomData data) {
        if(data==null) return null;
        var tag=data.copyTag();
        if(!tag.getStringOr("craftengine:id", "").startsWith("kaleidoscope_grilling:")) return null;
        var values=tag.getCompound("PublicBukkitValues").orElse(null);
        if(values==null || values.getByteOr("kaleidoscope_grilling:eating_alt",(byte)0)!=1) return null;
        var token=values.getStringOr("kaleidoscope_grilling:eating_token", "");
        if(token.length()!=36) return null;
        try{return UUID.fromString(token).toString().equals(token)?token:null;}
        catch(IllegalArgumentException invalid){return null;}
    }
}
