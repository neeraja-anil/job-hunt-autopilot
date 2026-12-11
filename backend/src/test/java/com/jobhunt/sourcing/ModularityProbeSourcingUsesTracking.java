package com.jobhunt.sourcing;

import com.jobhunt.tracking.ModularityProbeTrackingApi;

/** Test-only probe: sourcing may not depend on tracking. Imported only by {@code ModularityTests}. */
class ModularityProbeSourcingUsesTracking {

	ModularityProbeTrackingApi tracking;

}
