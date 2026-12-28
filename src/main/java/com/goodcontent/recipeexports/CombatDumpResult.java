package com.goodcontent.recipeexports;

record CombatDumpResult(boolean success, int sampledEntities, int excludedBosses, int errors, String output, String message) {
    static CombatDumpResult failure(String output, String message) {
        return new CombatDumpResult(false, 0, 0, 1, output,
                message == null || message.isBlank() ? "unknown error; see the server log for details" : message);
    }
}
