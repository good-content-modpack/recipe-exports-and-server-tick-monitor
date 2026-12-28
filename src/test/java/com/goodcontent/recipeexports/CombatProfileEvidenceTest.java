package com.goodcontent.recipeexports;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CombatProfileEvidenceTest {
    @Test void messageLessExportFailureDirectsOperatorToTheServerLog() {
        var result = CombatDumpResult.failure("combat-profile.json", new IllegalStateException().getMessage());
        assertFalse(result.success());
        assertEquals("combat-profile.json", result.output());
        assertTrue(result.message().contains("server log"));
        assertEquals("specific error", CombatDumpResult.failure("output", "specific error").message());
    }

    @Test void eachInvalidAttributeAndDiscardFailureIsLocalAndTheResultIsStrictJson() {
        var samples = new ArrayList<CombatArmorCanon.Sample>();
        var issues = new JsonArray();
        CombatProfileExporter.admitSample("test:bad_armor", Double.NaN, 0, 20, samples, issues);
        CombatProfileExporter.admitSample("test:bad_toughness", 2, Double.POSITIVE_INFINITY, 20, samples, issues);
        CombatProfileExporter.admitSample("test:bad_health", 4, 0, Double.NEGATIVE_INFINITY, samples, issues);
        CombatProfileExporter.admitSample("test:discard_failed", 1, 0, 20, samples, issues);
        CombatProfileExporter.discardSample("test:discard_failed", () -> { throw new IllegalStateException("discard failed"); }, issues);
        CombatProfileExporter.admitSample("test:following", 3, 0, 20, samples, issues);
        var profile = CombatProfileExporter.profile(samples, issues);
        String encoded = new GsonBuilder().create().toJson(profile);
        var decoded = JsonParser.parseString(encoded).getAsJsonObject();
        assertFalse(decoded.get("complete").getAsBoolean());
        assertEquals(2, decoded.getAsJsonArray("hostile_samples").size());
        assertEquals("test:following", decoded.getAsJsonArray("hostile_samples").get(1).getAsJsonObject().get("entity").getAsString());
        var fields = List.of("armor", "armor_toughness", "max_health", "discard");
        var entities = List.of("test:bad_armor", "test:bad_toughness", "test:bad_health", "test:discard_failed");
        assertEquals(fields.size(), issues.size());
        for (int i = 0; i < fields.size(); i++) {
            var issue = decoded.getAsJsonArray("issues").get(i).getAsJsonObject();
            assertEquals(fields.get(i), issue.get("field").getAsString());
            assertEquals(entities.get(i), issue.get("entity").getAsString());
        }
    }

    @Test void impossibleCanonIsReportedButRawFiniteObservationRemains() {
        var samples = new ArrayList<CombatArmorCanon.Sample>();
        var issues = new JsonArray();
        CombatProfileExporter.admitSample("test:above_cap", 24, 0, 20, samples, issues);
        var profile = CombatProfileExporter.profile(samples, issues);
        assertTrue(profile.get("armor_canon").isJsonNull());
        assertFalse(profile.get("complete").getAsBoolean());
        assertEquals(24, profile.getAsJsonArray("hostile_samples").get(0).getAsJsonObject().get("armor").getAsDouble());
        assertTrue(issues.get(0).getAsJsonObject().get("message").getAsString().contains("strictly ordered"));
    }
}
