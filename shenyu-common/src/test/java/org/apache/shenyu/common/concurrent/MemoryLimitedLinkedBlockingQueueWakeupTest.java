/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.shenyu.common.concurrent;

import net.bytebuddy.agent.ByteBuddyAgent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.instrument.Instrumentation;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemoryLimitedLinkedBlockingQueueWakeupTest {

    private static Instrumentation instrumentation;

    @BeforeAll
    static void initializeInstrumentation() {
        instrumentation = ByteBuddyAgent.install();
    }

    @Test
    void removalWakesTheBlockedPutWhoseValueFits() throws Exception {
        assertEligibleProducerWakes(false);
    }

    @Test
    void removalWakesTheTimedOfferWhoseValueFits() throws Exception {
        assertEligibleProducerWakes(true);
    }

    private void assertEligibleProducerWakes(final boolean timed) throws Exception {
        final byte[] removed = new byte[16];
        final byte[] retained = new byte[48];
        final byte[] large = new byte[64];
        final byte[] small = new byte[32];
        final long limit = instrumentation.getObjectSize(large) + instrumentation.getObjectSize(small) + 1;
        final MemoryLimitedLinkedBlockingQueue<byte[]> queue = new MemoryLimitedLinkedBlockingQueue<>(List.of(removed, retained), limit, instrumentation);
        final FutureTask<Boolean> largeResult = new FutureTask<>(() -> {
            queue.put(large);
            return true;
        });
        final FutureTask<Boolean> smallResult = new FutureTask<>(() -> {
            if (timed) {
                return queue.offer(small, 30, TimeUnit.SECONDS);
            }
            queue.put(small);
            return true;
        });
        final Thread largeProducer = new Thread(largeResult);
        final Thread smallProducer = new Thread(smallResult);
        try {
            largeProducer.start();
            awaitWaiting(largeProducer, Thread.State.WAITING);
            smallProducer.start();
            awaitWaiting(smallProducer, timed ? Thread.State.TIMED_WAITING : Thread.State.WAITING);
            assertSame(removed, queue.poll());
            assertTrue(smallResult.get(5, TimeUnit.SECONDS));
            assertFalse(largeResult.isDone());
            assertEquals(instrumentation.getObjectSize(retained) + instrumentation.getObjectSize(small), queue.getCurrentMemory());
            assertSame(retained, queue.take());
            assertTrue(largeResult.get(5, TimeUnit.SECONDS));
            assertSame(small, queue.poll());
            assertSame(large, queue.poll());
            assertEquals(0, queue.getCurrentMemory());
        } finally {
            largeProducer.interrupt();
            smallProducer.interrupt();
            largeProducer.join(5000);
            smallProducer.join(5000);
        }
    }

    private static void awaitWaiting(final Thread thread, final Thread.State state) throws InterruptedException {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (thread.getState() != state && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertEquals(state, thread.getState());
    }
}
