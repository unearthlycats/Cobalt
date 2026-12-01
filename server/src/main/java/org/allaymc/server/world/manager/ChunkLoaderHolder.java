package org.allaymc.server.world.manager;

import com.google.common.collect.Sets;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongComparator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import lombok.Getter;
import org.allaymc.api.annotation.NotThreadSafe;
import org.allaymc.api.entity.interfaces.EntityPlayer;
import org.allaymc.api.math.MathUtils;
import org.allaymc.api.player.Player;
import org.allaymc.api.utils.hash.HashUtils;
import org.allaymc.api.world.chunk.Chunk;
import org.allaymc.api.world.chunk.ChunkLoader;
import org.allaymc.api.world.manager.ChunkManager;
import org.allaymc.server.AllayServer;
import org.allaymc.server.concurrent.Channel;
import org.allaymc.server.concurrent.ChannelWorker;
import org.joml.Vector3i;

import java.util.Collection;
import java.util.Comparator;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import static org.allaymc.server.ServerSettings.WorldSettings.ChunkSendingStrategy.ASYNC;

/**
 * {@code ChunkLoaderHolder} tracks
 * a loader's desired circular chunk region, requested send queue, and
 * chunks already admitted for that loader. Crossing a chunk boundary rebuilds
 * the desired region and distance-ordered request queue, while each tick admits
 * a bounded batch of available chunks.
 *
 * <p>
 * A missing chunk at the queue head delays farther requests, preserving the
 * existing center-first admission policy. Actual players receive chunk data
 * synchronously or through an optional sender thread; other loaders still
 * acquire residency membership without network delivery. A delivery lock orders
 * asynchronous callbacks against viewer removal, preventing late entity spawns
 * after cleanup queues despawns. Radius changes alone do not trigger a region
 * rebuild until movement changes the loader's chunk position.
 *
 * @author daoge_cmd
 */
@NotThreadSafe
public final class ChunkLoaderHolder {

    /**
     * Chunk manager owning this loader holder.
     */
    private final ChunkManager chunkManager;
    /**
     * {@code chunkLoader} retains the loader whose location and radius are
     * queried during ticks. External changes must respect manager coordination.
     */
    @Getter
    private final ChunkLoader chunkLoader;
    /**
     * {@code player} holds the actual player controller captured at
     * construction, or {@code null} for loaders without player-specific
     * delivery.
     */
    private final Player player;
    /**
     * {@code chunkDistanceComparatorHashed} compares hashes using the loader's
     * current position. The loader location must remain stable during sorting.
     */
    private final LongComparator chunkDistanceComparatorHashed;
    /**
     * {@code chunkDistanceComparator} compares ready chunk references using the
     * loader's current position. Callers keep that location stable during sorting.
     */
    private final Comparator<Chunk> chunkDistanceComparator;
    /**
     * {@code sentChunks} stores hashes admitted for residency and delivery.
     * Its concurrent set lets the sender reject callbacks for removed chunks.
     */
    private final Set<Long> sentChunks;
    /**
     * {@code deliveryLock} orders async delivery callbacks with viewer removal.
     * Cleanup submits entity despawns only after earlier chunk spawns are queued.
     */
    private final Object deliveryLock;
    /**
     * {@code inRadiusChunks} holds the desired circular region from the last
     * chunk-position rebuild. Radius changes alone leave this set unchanged.
     */
    private final LongOpenHashSet inRadiusChunks;
    /**
     * {@code chunkSendingQueue} stores pending hashes in their rebuild-time
     * distance order. An unavailable head prevents admission of later entries.
     */
    private final LongArrayFIFOQueue chunkSendingQueue;
    /**
     * {@code asyncChunkSender} holds the sender created for actual players when
     * {@code ASYNC} is configured at construction. Later strategy changes do not
     * create it.
     */
    private AsyncChunkSender asyncChunkSender;
    /**
     * {@code lastLoaderChunkPosHashed} stores the last observed loader chunk
     * hash. Its initial {@code Long.MAX_VALUE} sentinel forces normal starting
     * locations through the first region rebuild.
     */
    private long lastLoaderChunkPosHashed;

    /**
     * Creates empty residency and sending state for the retained loader and
     * manager. An actual player receives a background sender only when {@code ASYNC} is
     * configured at construction. The initial location sentinel causes the
     * first ordinary tick to rebuild demand; the strategy must remain
     * compatible with the created sender. No chunks are requested until ticking
     * begins, and the loader must supply a radius suitable for queue sizing and
     * traversal.
     */
    ChunkLoaderHolder(ChunkManager chunkManager, ChunkLoader chunkLoader) {
        this.chunkManager = chunkManager;
        this.chunkLoader = chunkLoader;
        this.player = chunkLoader instanceof EntityPlayer p && p.isActualPlayer() ? p.getController() : null;
        this.chunkDistanceComparatorHashed = new HashedChunkDistanceComparator();
        this.chunkDistanceComparator = new ChunkDistanceComparator();
        this.sentChunks = ConcurrentHashMap.newKeySet();
        this.deliveryLock = new Object();
        this.inRadiusChunks = new LongOpenHashSet();
        this.chunkSendingQueue = new LongArrayFIFOQueue((chunkLoader.getChunkLoadingRadius() * 2 + 1) * (chunkLoader.getChunkLoadingRadius() * 2 + 1));
        if (isActualPlayer() && AllayServer.getSettings().worldSettings().chunkSendingStrategy() == ASYNC) {
            this.asyncChunkSender = new AsyncChunkSender();
        }
        this.lastLoaderChunkPosHashed = Long.MAX_VALUE;
    }

    /**
     * Stops and joins asynchronous delivery before detaching chunks and queuing
     * entity despawns. Cancellation discards queued chunks, while joining waits
     * for the active callback to finish submitting its entity traversal. Cleanup
     * then removes residency and queues despawns, preserving mailbox order
     * between spawn and removal work. Each phase starts only after the preceding
     * one returns normally; failures can leave partial cleanup, and the holder
     * cannot be registered again.
     */
    public void onRemoved() {
        if (asyncChunkSender != null) {
            asyncChunkSender.stop();
        }
        removeChunkLoaderInChunks(sentChunks);
        synchronized (deliveryLock) {
            if (isActualPlayer()) {
                sentChunks.forEach(player::removeChunk);
            }
        }
    }

    /**
     * Rebuilds desired chunks when the loader's floored chunk position changes,
     * then admits queued chunks. The rebuild updates the circular region,
     * detaches entries outside it, and replaces pending requests in distance
     * order. A radius-only change does not enter that path because movement is
     * the sole rebuild key. This method must run in the manager's coordinated
     * context; the asynchronous sender consumes a separate queue after
     * admission.
     */
    public void tick() {
        long currentLoaderChunkPosHashed;
        var floor = MathUtils.floor(chunkLoader.getLocation());
        // The movement hash is the only invalidation key, so staying within one
        // chunk preserves pending state even if the loader's radius changes.
        if ((currentLoaderChunkPosHashed = HashUtils.hashXZ(floor.x >> 4, floor.z >> 4)) != lastLoaderChunkPosHashed) {
            lastLoaderChunkPosHashed = currentLoaderChunkPosHashed;
            updateInRadiusChunks(floor);
            removeOutOfRadiusChunks();
            updateChunkSendingQueue();
        }
        sendQueuedChunks();
    }

    /**
     * Replaces the desired region with chunk hashes inside the loader's current
     * circular radius. The supplied block position must already be floored, so
     * shifting preserves the containing chunk for negative coordinates. Integer
     * offsets are filtered by squared distance before the loader's chunk origin
     * is added. The resulting set describes demand only; loading requests and
     * residency attachment occur in later phases using differences against
     * admitted chunks.
     */
    private void updateInRadiusChunks(Vector3i currentPos) {
        inRadiusChunks.clear();
        // The input is already floored, so shifting preserves negative chunk
        // boundaries.
        var loaderChunkX = currentPos.x >> 4;
        var loaderChunkZ = currentPos.z >> 4;
        var chunkLoadingRadius = chunkLoader.getChunkLoadingRadius();
        for (int rx = -chunkLoadingRadius; rx <= chunkLoadingRadius; rx++) {
            for (int rz = -chunkLoadingRadius; rz <= chunkLoadingRadius; rz++) {
                if (!isChunkInRadius(rx, rz, chunkLoadingRadius)) {
                    continue;
                }

                var chunkX = loaderChunkX + rx;
                var chunkZ = loaderChunkZ + rz;
                var hashXZ = HashUtils.hashXZ(chunkX, chunkZ);
                inRadiusChunks.add(hashXZ);
            }
        }
    }

    /**
     * Detaches admitted chunks that no longer belong to the desired region.
     * Missing chunks are skipped during detachment. The sender and this method
     * coordinate through {@code deliveryLock}: a callback either finishes and
     * queues its entity traversal before cleanup queues despawns, or observes
     * that the hash has left {@code sentChunks} and skips delivery. The set
     * difference is consumed before mutation, and no client acknowledgment is
     * awaited, so transport receipt is outside this ordering guarantee.
     */
    @SuppressWarnings("DataFlowIssue")
    private void removeOutOfRadiusChunks() {
        var difference = Sets.difference(sentChunks, inRadiusChunks);
        removeChunkLoaderInChunks(difference);
        synchronized (deliveryLock) {
            if (isActualPlayer()) {
                difference.forEach(player::removeChunk);
            }
            sentChunks.removeAll(difference);
        }
    }

    /**
     * Detaches this loader from currently accessible chunks identified by the
     * supplied hashes. Missing or unloading chunks are skipped rather than
     * loaded, so cleanup does not create new residency work.
     */
    private void removeChunkLoaderInChunks(Set<Long> chunkHashes) {
        chunkHashes.stream()
                .map(chunkManager::getChunk)
                // Normal lookup hides missing or unloading chunks; cleanup
                // skips those entries instead of starting loads solely to
                // remove a loader reference.
                .filter(Objects::nonNull)
                .forEach(chunk -> chunk.removeChunkLoader(chunkLoader));
    }

    /**
     * Replaces pending requests with desired chunk hashes not already admitted
     * for this loader. The difference is sorted using the loader's current
     * location, and each chunk receives a load request before its hash is
     * enqueued. Load futures are intentionally not awaited here; later ticks
     * poll availability in queue order. Rebuilding discards old pending order
     * but retains the sent set so already admitted chunks are not resent.
     */
    @SuppressWarnings("ALL")
    private void updateChunkSendingQueue() {
        chunkSendingQueue.clear();
        // Retaining admitted hashes across rebuilds prevents duplicate deliveries,
        // while replacing pending hashes drops demand that no longer belongs to the region.
        var difference = Sets.difference(inRadiusChunks, sentChunks);
        difference.stream().sorted(chunkDistanceComparatorHashed).forEachOrdered(chunkHash -> {
            // Load submission and queue admission are separate phases: later
            // ticks poll availability, so this loop does not block on storage
            // or generation futures.
            chunkManager.loadChunk(chunkHash);
            chunkSendingQueue.enqueue(chunkHash);
        });
    }

    /**
     * Admits available chunks from the distance-ordered queue until its attempt
     * limit or first unavailable head. An unavailable hash is restored to the
     * head so farther chunks cannot overtake that admission dependency. The
     * do-while loop still makes one attempt for a nonempty queue when the
     * configured limit is nonpositive.
     *
     * <p>
     * Each admitted chunk gains loader membership before player delivery.
     * Synchronous delivery sorts the ready batch again; asynchronous delivery
     * records hashes before publishing callbacks, which recheck membership under
     * {@code deliveryLock}. Recording first prevents a fast worker from rejecting
     * a valid newly admitted chunk. Out-of-radius removal uses the same lock, so
     * stale callbacks cannot queue entity spawns after their matching despawns.
     * A sender must already exist when {@code ASYNC} is selected, and delivery
     * failures do not roll back preceding residency changes.
     */
    private void sendQueuedChunks() {
        if (chunkSendingQueue.isEmpty()) {
            return;
        }

        var chunkReadyToSend = new Long2ObjectOpenHashMap<Chunk>();
        int sentChunkCount = 0;
        do {
            sentChunkCount++;
            var chunkHash = chunkSendingQueue.dequeueLong();
            var chunk = chunkManager.getChunk(chunkHash);
            if (chunk == null) {
                // Restore the unavailable head before ending this attempt batch, so
                // farther queued chunks cannot overtake its center-first admission order.
                chunkSendingQueue.enqueueFirst(chunkHash);
                break;
            }

            chunk.addChunkLoader(chunkLoader);
            chunkReadyToSend.put(chunkHash, chunk);
        } while (!chunkSendingQueue.isEmpty() && sentChunkCount < chunkLoader.getChunkMaxSendCountPerTick());

        boolean recordedBeforeAsyncDelivery = false;
        if (!chunkReadyToSend.isEmpty()) {
            if (isActualPlayer()) {
                // Non-player loaders still retain chunk residency; only actual players
                // enter this controller-specific delivery path after attachment.
                var chunkSendingStrategy = AllayServer.getSettings().worldSettings().chunkSendingStrategy();
                if (chunkSendingStrategy == ASYNC) {
                    synchronized (deliveryLock) {
                        sentChunks.addAll(chunkReadyToSend.keySet());
                        asyncChunkSender.addChunkToSendingQueue(chunkReadyToSend.values());
                    }
                    recordedBeforeAsyncDelivery = true;
                } else {
                    // The ready map has no distance ordering, so synchronous delivery
                    // sorts again before invoking player callbacks for the admitted batch.
                    chunkReadyToSend.values()
                            .stream()
                            .sorted(chunkDistanceComparator)
                            .forEachOrdered(player::viewChunk);
                }
            }

            if (!recordedBeforeAsyncDelivery) {
                sentChunks.addAll(chunkReadyToSend.keySet());
            }
        }
    }

    /**
     * Delivers an admitted chunk only while its hash remains in the current
     * sent set. The lock spans the player callback because {@code viewChunk}
     * submits entity traversal to the dimension mailbox; cleanup takes the same
     * lock before queuing despawns. This orders server-side viewer mutations but
     * does not wait for client packet receipt or recover a rejected packet.
     */
    private void deliverAsyncChunk(Chunk chunk) {
        synchronized (deliveryLock) {
            if (sentChunks.contains(HashUtils.hashXZ(chunk.getX(), chunk.getZ()))) {
                player.viewChunk(chunk);
            }
        }
    }

    /**
     * Returns whether relative chunk offsets lie within the inclusive circular
     * radius. Squared integer arithmetic avoids square roots, but callers must
     * keep offsets and radius small enough to avoid overflow.
     */
    private boolean isChunkInRadius(int chunkX, int chunkZ, int radius) {
        return chunkX * chunkX + chunkZ * chunkZ <= radius * radius;
    }

    /**
     * Returns whether construction captured an actual player controller for
     * delivery.
     */
    private boolean isActualPlayer() {
        return this.player != null;
    }

    /**
     * {@code AsyncChunkSender} delivers admitted chunks from an unbounded
     * {@link Channel} on one managed virtual-thread {@link ChannelWorker}.
     * Stopping cancels queued chunks and waits for an in-flight delivery callback.
     */
    private class AsyncChunkSender {

        /**
         * {@code worker} owns the single-consumer chunk delivery channel and
         * virtual thread; {@code stop()} discards queued entries and joins
         * completion of any in-flight callback.
         */
        private final ChannelWorker<Chunk> worker;

        /**
         * Starts a named virtual-thread worker that consumes admitted chunks
         * and delivers them through the captured player controller. Per-chunk
         * callback failures are logged by {@link ChannelWorker} so isolated
         * encoding errors do not terminate subsequent chunk delivery.
         */
        public AsyncChunkSender() {
            Channel<Chunk> channel = Channel.unbounded();
            this.worker = ChannelWorker.start(
                    "Async Chunk Sender #" + player.getOriginName(),
                    true,
                    channel,
                    ChunkLoaderHolder.this::deliverAsyncChunk
            );
        }

        /**
         * Publishes shared chunk references for asynchronous delivery until the
         * batch finishes or a closed channel rejects further entries.
         */
        public void addChunkToSendingQueue(Collection<Chunk> chunks) {
            var channel = worker.channel();
            for (var chunk : chunks) {
                if (!channel.trySend(chunk)) {
                    // Stop iterating once stop() has closed the channel so post-removal
                    // submissions cannot retain chunk references in a dead sender.
                    break;
                }
            }
        }

        /**
         * Cancels queued delivery and interrupts the sender, then waits for any
         * in-flight callback to finish before viewer cleanup can begin.
         */
        public void stop() {
            worker.shutdownNow();
            worker.join();
        }
    }

    /**
     * {@code HashedChunkDistanceComparator} orders pending chunk hashes by
     * squared distance from the loader's current chunk position. Each comparison
     * rereads that location, which must remain stable during sorting.
     */
    private final class HashedChunkDistanceComparator implements LongComparator {
        /**
         * Compares squared horizontal chunk distances from the loader's current
         * floored position. Equal distances compare as zero without a
         * coordinate tie-breaker; the caller must keep the loader location
         * stable during sorting and avoid integer-distance overflow.
         */
        @Override
        public int compare(long chunkHash1, long chunkHash2) {
            var floor = MathUtils.floor(chunkLoader.getLocation());
            // Flooring before shifting keeps negative positions in their containing chunk.
            var loaderChunkX = floor.x >> 4;
            var loaderChunkZ = floor.z >> 4;
            var chunkDX1 = loaderChunkX - HashUtils.getXFromHashXZ(chunkHash1);
            var chunkDZ1 = loaderChunkZ - HashUtils.getZFromHashXZ(chunkHash1);
            var chunkDX2 = loaderChunkX - HashUtils.getXFromHashXZ(chunkHash2);
            var chunkDZ2 = loaderChunkZ - HashUtils.getZFromHashXZ(chunkHash2);
            return Integer.compare(
                    chunkDX1 * chunkDX1 + chunkDZ1 * chunkDZ1,
                    chunkDX2 * chunkDX2 + chunkDZ2 * chunkDZ2
            );
        }
    }

    /**
     * {@code ChunkDistanceComparator} orders ready chunk references by squared
     * distance from the loader's current chunk position. Each comparison rereads
     * that location, which must remain stable during sorting.
     */
    private final class ChunkDistanceComparator implements Comparator<Chunk> {
        /**
         * Compares squared horizontal chunk distances from the loader's current
         * floored position. Equal distances compare as zero without a
         * coordinate tie-breaker; the caller must keep the loader location
         * stable during sorting and avoid integer-distance overflow.
         */
        @Override
        public int compare(Chunk c1, Chunk c2) {
            var floor = MathUtils.floor(chunkLoader.getLocation());
            // Flooring before shifting keeps negative positions in their containing chunk.
            var loaderChunkX = floor.x >> 4;
            var loaderChunkZ = floor.z >> 4;
            var chunkDX1 = loaderChunkX - c1.getX();
            var chunkDZ1 = loaderChunkZ - c1.getZ();
            var chunkDX2 = loaderChunkX - c2.getX();
            var chunkDZ2 = loaderChunkZ - c2.getZ();
            return Integer.compare(
                    chunkDX1 * chunkDX1 + chunkDZ1 * chunkDZ1,
                    chunkDX2 * chunkDX2 + chunkDZ2 * chunkDZ2
            );
        }
    }
}
