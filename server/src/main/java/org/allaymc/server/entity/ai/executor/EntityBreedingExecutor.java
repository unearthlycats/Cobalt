package org.allaymc.server.entity.ai.executor;

import org.allaymc.api.entity.Entity;
import org.allaymc.api.entity.EntityInitInfo;
import org.allaymc.api.entity.ai.behavior.BehaviorExecutor;
import org.allaymc.api.entity.ai.memory.MemoryTypes;
import org.allaymc.api.entity.interfaces.EntityAnimal;
import org.allaymc.api.entity.interfaces.EntityIntelligent;
import org.allaymc.api.math.location.Location3d;
import org.joml.primitives.AABBd;
import org.joml.Vector3d;

import static org.allaymc.server.entity.ai.executor.EntityControlHelper.*;

/**
 * {@code EntityBreedingExecutor} pairs same-type intelligent entities, guides them together, and creates one offspring.
 * The lower runtime-ID participant owns completion, while both participants retain reciprocal spouse IDs; partner
 * discovery uses local spatial candidates instead of scanning the entire dimension.
 *
 * <p>
 * Pair acquisition reserves the initiator's spouse memory before claiming the candidate's memory. Only an entity with
 * a lower runtime ID may initiate with a higher-ID candidate, so reciprocal AI ticks cannot both become offspring
 * owners. Each per-entity reservation uses {@code putIfAbsent}; a losing candidate claim clears only the initiator's
 * reservation, preventing concurrent pairings from overwriting one another. {@code findSpouse} reads local physics
 * bounds during the parallel AI phase before physics updates, and pair memories change only after {@code claimPair}
 * reserves both participants.
 *
 * <p>
 * The execution timer begins at activation rather than at pairing. The initiator creates offspring only after the
 * configured duration and within the completion radius; paired executions otherwise time out after an additional
 * buffer. An execution finding no spouse keeps searching. Stop and interruption clear route and look intent and remove
 * spouse memories only when those entries still name this pairing, so delayed cleanup cannot erase a newer claim.
 *
 * @author daoge_cmd
 */
public class EntityBreedingExecutor implements BehaviorExecutor {

    /**
     * {@code FINDING_RANGE} limits local partner discovery and exact eligibility to sixteen blocks.
     */
    protected static final int FINDING_RANGE = 16;
    /**
     * {@code FINDING_RANGE_SQUARED} compares candidates to {@code FINDING_RANGE} without square roots.
     */
    protected static final int FINDING_RANGE_SQUARED = FINDING_RANGE * FINDING_RANGE;

    /**
     * Minimum breeding execution ticks.
     */
    protected final int duration;
    /**
     * Partner approach movement speed.
     */
    protected final float speed;

    // tickCounter measures the activation lifetime while spouse and isInitiator
    // identify the pairing and its baby-creation owner. lastTargetPos independently
    // records when partner movement last justified a new route request.
    /**
     * Execution ticks since activation.
     */
    protected int tickCounter;
    /**
     * Selected or resolved breeding partner.
     */
    protected Entity spouse;
    /**
     * Baby creation responsibility flag.
     */
    protected boolean isInitiator;
    /**
     * Latest position used for repathing.
     */
    protected Vector3d lastTargetPos;

    /**
     * Creates a breeding executor with the supplied execution duration and
     * movement speed.
     */
    public EntityBreedingExecutor(int duration, float speed) {
        this.duration = duration;
        this.speed = speed;
    }

    /**
     * Resets local pairing state and installs the approach movement speed.
     * Existing spouse memory remains available for the first execution to resolve a pairing already established by
     * the lower-ID participant; the supplied duration and speed are retained without range validation.
     */
    @Override
    public void onStart(EntityIntelligent entity) {
        tickCounter = 0;
        spouse = null;
        isInitiator = false;
        lastTargetPos = null;
        entity.setMovementSpeed(speed);
    }

    /**
     * Resolves or acquires a reciprocal partner, updates approach targets, and checks breeding completion.
     * Only the lower-ID participant may claim a higher-ID candidate, and both spouse memories must be reserved before
     * either executor treats the pair as established.
     *
     * <p>
     * The initiator spawns after the configured duration when partners are within two blocks, then clears both love
     * flags. Paired work stops after the duration plus buffer, while missing partners and failed claims continue
     * searching. Partner movement exceeding one block requests another path, and both participants look toward the
     * partner's eyes.
     */
    @Override
    public boolean execute(EntityIntelligent entity) {
        tickCounter++;

        if (spouse == null || spouse.isDead()) {
            spouse = null;
            isInitiator = false;
            var spouseId = entity.getMemoryStorage().get(MemoryTypes.ENTITY_SPOUSE);
            if (spouseId != null) {
                var resolved = entity.getDimension().getEntityManager().getEntity(spouseId);
                if (resolved instanceof EntityIntelligent spouseIntelligent
                        && !resolved.isDead()
                        && spouseIntelligent.getMemoryStorage().get(MemoryTypes.ENTITY_SPOUSE) != null
                        && spouseIntelligent.getMemoryStorage().get(MemoryTypes.ENTITY_SPOUSE) == entity.getRuntimeId()) {
                    spouse = resolved;
                    isInitiator = entity.getRuntimeId() < spouse.getRuntimeId();
                } else {
                    entity.getMemoryStorage().clear(MemoryTypes.ENTITY_SPOUSE);
                }
            }

            if (spouse == null) {
                var candidate = findSpouse(entity);
                if (candidate == null) {
                    // Partner absence skips the timeout below, so discovery retries on later behavior ticks.
                    return true;
                }
                if (!claimPair(entity, candidate)) {
                    return true;
                }
                spouse = candidate;
                isInitiator = true;
            }
        }

        // Ignore partner movement of one block or less when refreshing the route.
        var spouseLoc = spouse.getLocation();
        var targetPos = new Vector3d(spouseLoc.x(), spouseLoc.y(), spouseLoc.z());
        if (lastTargetPos == null || lastTargetPos.distanceSquared(targetPos) > 1.0) {
            setRouteTarget(entity, targetPos);
            lastTargetPos = targetPos;
        }

        setLookTarget(entity, new Vector3d(
                spouseLoc.x(), spouseLoc.y() + spouse.getEyeHeight(), spouseLoc.z()
        ));

        if (isInitiator) {
            double distSq = entity.getLocation().distanceSquared(spouseLoc);
            // Completion requires partners within two blocks after the configured duration.
            if (distSq < 4.0 && tickCounter >= duration) {
                spawnBaby(entity);
                entity.getMemoryStorage().put(MemoryTypes.IS_IN_LOVE, false);
                if (spouse instanceof EntityIntelligent spouseIntelligent) {
                    spouseIntelligent.getMemoryStorage().put(MemoryTypes.IS_IN_LOVE, false);
                }
                return false;
            }
        }

        // Allow paired participants sixty additional ticks to close the remaining distance.
        return tickCounter < duration + 60;
    }

    /**
     * Clears route and look intent for both retained participants and removes only matching spouse entries.
     * Local ownership is reset without restoring movement speed or deleting a memory that now belongs to another pair.
     */
    @Override
    public void onStop(EntityIntelligent entity) {
        clearEntityState(entity);
        if (spouse instanceof EntityIntelligent spouseIntelligent) {
            clearEntityState(spouseIntelligent);
            clearSpouseEntry(spouseIntelligent, entity.getRuntimeId());
            clearSpouseEntry(entity, spouse.getRuntimeId());
        }
        spouse = null;
        isInitiator = false;
        lastTargetPos = null;
    }

    /**
     * Uses normal-stop cleanup to release both participants' retained pairing
     * memories.
     */
    @Override
    public void onInterrupt(EntityIntelligent entity) {
        onStop(entity);
    }

    /**
     * Clears one participant's route and look targets while preserving spouse ownership for the paired cleanup.
     * Removing the route target also clears movement segment endpoints; love eligibility and movement speed remain unchanged.
     */
    protected void clearEntityState(EntityIntelligent entity) {
        removeRouteTarget(entity);
        removeLookTarget(entity);
    }

    /**
     * Clears a spouse entry only when it still names the expected partner.
     */
    protected void clearSpouseEntry(EntityIntelligent entity, long expectedPartnerId) {
        var storedPartnerId = entity.getMemoryStorage().get(MemoryTypes.ENTITY_SPOUSE);
        if (storedPartnerId != null && storedPartnerId == expectedPartnerId) {
            entity.getMemoryStorage().clear(MemoryTypes.ENTITY_SPOUSE);
        }
    }

    /**
     * Reserves both spouse memories so concurrent initiators cannot overwrite a shared candidate.
     * The caller must pass a higher-ID candidate, and both per-entity claims must succeed before the pair becomes
     * visible to either executor. A failed candidate claim rolls back the initiator's newly reserved memory, leaving
     * the existing owner untouched; callers must retry discovery rather than treating a failed claim as a pair.
     */
    protected boolean claimPair(EntityIntelligent entity, EntityIntelligent candidate) {
        if (candidate.getRuntimeId() <= entity.getRuntimeId()) {
            return false;
        }
        var entityMemory = entity.getMemoryStorage();
        // Reserve the caller first so competing attempts fail before claiming another entity.
        if (!entityMemory.putIfAbsent(MemoryTypes.ENTITY_SPOUSE, candidate.getRuntimeId())) {
            return false;
        }

        if (!candidate.getMemoryStorage().putIfAbsent(MemoryTypes.ENTITY_SPOUSE, entity.getRuntimeId())) {
            // Release the newly inserted caller claim after losing the candidate reservation.
            entityMemory.clear(MemoryTypes.ENTITY_SPOUSE);
            return false;
        }
        return true;
    }

    /**
     * Returns the nearest eligible higher-ID candidate of the same entity type within the configured squared radius.
     * The physics engine supplies local AABB-overlap candidates, which are then filtered by exact distance, liveness,
     * love state, species, baby status, runtime-ID ownership, and spouse reservation. This avoids walking every entity
     * in the dimension on repeated partner searches while retaining a squared-distance comparison without square roots.
     * The selected candidate is not reserved until {@code claimPair} succeeds, so concurrent discovery still requires
     * atomic memory claims before either executor treats the pair as established.
     */
    protected EntityIntelligent findSpouse(EntityIntelligent entity) {
        if (entity instanceof EntityAnimal animal && animal.isBaby()) {
            return null;
        }

        EntityIntelligent nearest = null;
        double nearestDistSq = Double.MAX_VALUE;

        var location = entity.getLocation();
        var searchBounds = new AABBd(
                location.x() - FINDING_RANGE, location.y() - FINDING_RANGE, location.z() - FINDING_RANGE,
                location.x() + FINDING_RANGE, location.y() + FINDING_RANGE, location.z() + FINDING_RANGE
        );
        var candidates = entity.getDimension().getEntityManager().getPhysicsService()
                .computeCollidingEntities(searchBounds);
        for (var candidate : candidates) {
            if (candidate == entity) continue;
            if (candidate.getEntityType() != entity.getEntityType()) continue;
            if (!(candidate instanceof EntityIntelligent candidateIntelligent)) continue;
            if (candidate.getRuntimeId() <= entity.getRuntimeId() || candidate.isDead()) continue;
            if (!candidateIntelligent.getMemoryStorage().get(MemoryTypes.IS_IN_LOVE)) continue;
            if (candidate instanceof EntityAnimal animal && animal.isBaby()) continue;
            if (candidateIntelligent.getMemoryStorage().get(MemoryTypes.ENTITY_SPOUSE) != null) continue;

            double distSq = location.distanceSquared(candidate.getLocation());
            if (distSq > FINDING_RANGE_SQUARED) continue;
            if (distSq < nearestDistSq) {
                nearestDistSq = distSq;
                nearest = candidateIntelligent;
            }
        }

        return nearest;
    }

    /**
     * Creates a same-type entity at the parent's current location and publishes it to the dimension.
     * Animal offspring enter baby state before publication, so the entity manager receives the completed offspring
     * state; non-animal factory results are published without animal-specific mutation. Factory or manager failures
     * propagate to the behavior caller, and this method does not attempt a second spawn after failure within this
     * execution.
     */
    protected void spawnBaby(EntityIntelligent entity) {
        var loc = entity.getLocation();
        var babyLoc = new Location3d(loc.x(), loc.y(), loc.z(), loc.dimension());
        var baby = entity.getEntityType().createEntity(
                EntityInitInfo.builder().loc(babyLoc).build()
        );
        if (baby instanceof EntityAnimal animalBaby) {
            animalBaby.setBaby(true);
        }
        entity.getDimension().getEntityManager().addEntity(baby);
    }
}
