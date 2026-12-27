package com.goodcontent.runtimetestsupport.fixture;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;

/** Flat native checkpoint records: no Gson defaults, coercions, or duplicated fields. */
public final class FixtureReceipt {
    private FixtureReceipt() {}

    public static JsonObject parse(String source) throws IOException {
        var result = new JsonObject();
        try (var in = new JsonReader(new StringReader(source))) {
            in.beginObject();
            while (in.hasNext()) {
                String key = in.nextName();
                if (result.has(key)) throw new IllegalArgumentException("duplicate checkpoint field " + key);
                switch (in.peek()) {
                    case STRING -> result.addProperty(key, in.nextString());
                    case BOOLEAN -> result.addProperty(key, in.nextBoolean());
                    case NUMBER -> {
                        String value = in.nextString();
                        if (!value.matches("0|-?[1-9][0-9]*")) throw new IllegalArgumentException("nonintegral checkpoint field " + key);
                        result.addProperty(key, Long.parseLong(value));
                    }
                    default -> throw new IllegalArgumentException("unsupported checkpoint field " + key);
                }
            }
            in.endObject();
            if (in.peek() != JsonToken.END_DOCUMENT) throw new IllegalArgumentException("trailing checkpoint data");
        }
        return result;
    }

    private static JsonPrimitive field(JsonObject object, String key) {
        if (!(object.get(key) instanceof JsonPrimitive primitive))
            throw new IllegalArgumentException("missing required checkpoint field " + key);
        return primitive;
    }

    public static String text(JsonObject object, String key) {
        var value = field(object, key);
        if (!value.isString() || value.getAsString().isBlank()) throw new IllegalArgumentException("invalid checkpoint text " + key);
        return value.getAsString();
    }

    public static long integer(JsonObject object, String key) {
        var value = field(object, key);
        if (!value.isNumber()) throw new IllegalArgumentException("invalid checkpoint integer " + key);
        return Long.parseLong(value.getAsString());
    }

    public static boolean flag(JsonObject object, String key) {
        var value = field(object, key);
        if (!value.isBoolean()) throw new IllegalArgumentException("invalid checkpoint boolean " + key);
        return value.getAsBoolean();
    }

    public static void trader(JsonObject object, String expectedRuntime) {
        if (!text(object, "schema").equals("bc.gameplay_trader_restart.v1") || !text(object, "runtimeHash").equals(expectedRuntime))
            throw new IllegalArgumentException("trader checkpoint schema or runtime changed");
        for (String key : new String[]{"run", "nonce", "player", "world", "clientHash", "serverHash", "supportHash", "trader", "fireBlock"})
            text(object, key);
        long nativeTick = integer(object, "nativeTick");
        long countdown = integer(object, "countdown");
        integer(object, "post"); integer(object, "fire");
        if (integer(object, "process") <= 0 || nativeTick < 0 || integer(object, "expiry") <= nativeTick || countdown <= 0 || countdown > 12000)
            throw new IllegalArgumentException("invalid trader checkpoint process or native tick interval");
    }

    public static void campaign(JsonObject object, long minimumNanos) {
        if (!text(object, "schema").equals("bc.observed_campaign_presence.v1")
                || !text(object, "history_origin").equals("observed_native_online_ticks"))
            throw new IllegalArgumentException("campaign checkpoint schema or history provenance changed");
        for (String key : new String[]{"run", "nonce", "player", "world", "worldIdentity", "candidateClient", "candidateServer", "runtimeHash", "supportHash"})
            text(object, key);
        if (!flag(object, "half")) throw new IllegalArgumentException("campaign first visit not completed");
        for (String key : new String[]{"resumed", "complete", "beforeFamiliar", "halfFamiliar", "resumeFamiliar", "finalFamiliar"})
            if (flag(object, key)) throw new IllegalArgumentException("unexpected campaign checkpoint flag " + key);
        for (String key : new String[]{"offline_ticks_counted", "secondTicks", "secondNanos", "secondNativeStart", "secondNativeEnd", "secondMonotonicStart", "secondMonotonicEnd"})
            if (integer(object, key) != 0) throw new IllegalArgumentException("campaign checkpoint contains offline or second-visit evidence");
        long firstTick = integer(object, "firstNativeStart"), endTick = integer(object, "firstNativeEnd");
        long ticks = integer(object, "firstTicks"), nanos = integer(object, "firstNanos");
        long span = Math.subtractExact(integer(object, "firstMonotonicEnd"), integer(object, "firstMonotonicStart"));
        if (firstTick < 0 || endTick < firstTick || integer(object, "lastNativeTick") != endTick
                || ticks < 18_000 || ticks >= 36_000 || ticks - 1 > endTick - firstTick || nanos < minimumNanos || nanos > span)
            throw new IllegalArgumentException("campaign checkpoint lacks a valid first native interval");
    }
}
