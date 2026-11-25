package com.hexvane.aetherhaven.tenancy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** What {@link TenancyGuardCheck} expects a visitor to be refused, by the owner's Q5 ruling. */
final class TenancyGuardExpectations {
    private TenancyGuardExpectations() {}

    /** @return null when every probe matched, else what did not */
    @Nullable
    static String judge(@Nonnull Map<String, Boolean> refused, boolean daylight) {
        List<String> wrong = new ArrayList<>();
        expect(refused, "town shop spot", !daylight, wrong);
        expect(refused, "town shop door", !daylight, wrong);
        expect(refused, "town shop safe", true, wrong);
        expect(refused, "town shop chest", true, wrong);
        expect(refused, "rented shop spot", !daylight, wrong);
        expect(refused, "rented shop door", !daylight, wrong);
        expect(refused, "rented shop sign", false, wrong);
        expect(refused, "rented shop safe", true, wrong);
        expect(refused, "rented stock chest", true, wrong);
        expect(refused, "rented strongroom door", true, wrong);
        return wrong.isEmpty() ? null : String.join(", ", wrong);
    }

    private static void expect(Map<String, Boolean> refused, String probe, boolean shouldRefuse, List<String> wrong) {
        Boolean got = refused.get(probe);
        if (got == null) {
            wrong.add(probe + " not probed");
        } else if (got != shouldRefuse) {
            wrong.add(probe + (shouldRefuse ? " should be refused" : " should be allowed"));
        }
    }
}
