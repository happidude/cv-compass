package com.cvcompass.backend.candidate.mapping;

import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** Province keys the read model derives from PROFILES columns; they are never stored in BASIC. */
public final class DerivedBasic {
    public static final Set<String> KEYS = Set.of("hometownProvince", "locationProvince");

    private DerivedBasic() {}

    /** A copy without the derived keys, or the input itself when it is not an object. */
    public static JsonNode strip(JsonNode basic) {
        if (basic == null || !basic.isObject()) return basic;
        var copy = (ObjectNode) basic.deepCopy();
        copy.remove(KEYS);
        return copy;
    }
}
