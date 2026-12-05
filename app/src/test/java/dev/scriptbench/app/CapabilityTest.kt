package dev.scriptbench.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapabilityTest {
    @Test fun javascriptErrorIdentifiesRequiredCapability() {
        for (capability in Capability.entries) {
            assertEquals(capability, Capability.fromDenial(capability.denialMessage))
            assertEquals(capability, Capability.fromDenial("Error: ${capability.denialMessage}\n    at pump (bootstrap.js:63:33)"))
        }
    }

    @Test fun unrelatedErrorsDoNotOfferPermissionChanges() {
        assertNull(Capability.fromDenial(""))
        assertNull(Capability.fromDenial("Error: Only HTTPS URLs without embedded credentials are allowed"))
        assertNull(Capability.fromDenial("Error: Permission required: unknown"))
    }
}
