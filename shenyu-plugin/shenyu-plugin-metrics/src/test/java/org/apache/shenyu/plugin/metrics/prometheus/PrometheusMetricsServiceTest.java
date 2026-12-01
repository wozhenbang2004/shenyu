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

package org.apache.shenyu.plugin.metrics.prometheus;

import io.prometheus.client.CollectorRegistry;
import io.prometheus.client.Gauge;
import io.prometheus.client.exporter.HTTPServer;
import org.apache.shenyu.common.config.ShenyuConfig.MetricsConfig;
import org.apache.shenyu.common.metrics.LoggingQueueMetrics;
import org.apache.shenyu.common.metrics.LoggingQueueMetrics.Mode;
import org.apache.shenyu.common.utils.GsonUtils;
import org.apache.shenyu.common.utils.ReflectUtils;
import org.apache.shenyu.plugin.metrics.constant.LabelNames;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.net.URI;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.hamcrest.CoreMatchers.is;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Test cases for PrometheusMetricsTrackerManager.
 */
public final class PrometheusMetricsServiceTest {

    private static final PrometheusMetricsService SERVICE = new PrometheusMetricsService();

    @BeforeEach
    public void init() {
        CollectorRegistry.defaultRegistry.clear();
    }
    
    @Test
    public void testRegistersLoggingQueueMetrics() {
        LoggingQueueMetrics metrics = new LoggingQueueMetrics(getClass(), Mode.SINGLE, () -> 2, () -> 10);
        try {
            metrics.register();
            MetricsConfig config = new MetricsConfig();
            config.setProps(new Properties());
            PrometheusMetricsService service = new PrometheusMetricsService();
            ReflectionTestUtils.invokeMethod(service, "register", config);
            ReflectionTestUtils.invokeMethod(service, "register", config);
            assertEquals(2.0, CollectorRegistry.defaultRegistry.getSampleValue(LabelNames.LOGGING_QUEUE_SIZE,
                    new String[]{"collector", "mode"}, new String[]{getClass().getName(), "single"}));
        } finally {
            metrics.unregister();
            CollectorRegistry.defaultRegistry.clear();
        }
    }

    @Test
    public void testRegistered() throws NoSuchFieldException, IllegalAccessException {
        AtomicBoolean registered = (AtomicBoolean) ReflectUtils.getFieldValue(SERVICE, "registered");
        assertNotNull(registered);
        registered.set(true);
        String jmxConfig = GsonUtils.getInstance().toJson("whitelistObjectNames:org.apache.cassandra.metrics:type=ColumnFamily");
        MetricsConfig metricsConfig = new MetricsConfig();
        metricsConfig.setName("test");
        metricsConfig.setPort(10119);
        metricsConfig.setJmxConfig(jmxConfig);
        SERVICE.start(metricsConfig, new PrometheusMetricsRegister());
        Field field = PrometheusMetricsService.class.getDeclaredField("server");
        field.setAccessible(true);
        HTTPServer httpServer = (HTTPServer) field.get(SERVICE);
        assertNotNull(httpServer);
        MatcherAssert.assertThat(httpServer.getPort(), is(10119));
        assertTrue(SERVICE.getRegistered().get());
    }
    
    @Test
    public void testRestartPreservesSharedCollectors() throws IOException {
        final Gauge applicationGauge = Gauge.build().name("shenyu_exporter_restart_application")
                .help("Application gauge for the exporter restart test.").register();
        applicationGauge.set(7);
        final PrometheusMetricsRegister register = new PrometheusMetricsRegister();
        register.registerCounter("shenyu_exporter_restart_requests", null, "Requests before and after an exporter restart.");
        register.counterIncrement("shenyu_exporter_restart_requests", null, 1);
        final MetricsConfig config = new MetricsConfig();
        config.setHost("127.0.0.1");
        config.setPort(0);
        config.setProps(new Properties());
        final PrometheusMetricsService service = new PrometheusMetricsService();
        final LoggingQueueMetrics queue = new LoggingQueueMetrics(getClass(), Mode.SINGLE, () -> 2, () -> 10);
        queue.register();
        try {
            service.start(config, register);
            final String initial = scrape(service);
            assertTrue(initial.contains("shenyu_exporter_restart_application 7.0"));
            assertTrue(initial.contains("shenyu_exporter_restart_requests_total 1.0"));

            service.stop();
            register.counterIncrement("shenyu_exporter_restart_requests", null, 2);
            service.start(config, register);

            final String restarted = scrape(service);
            assertTrue(restarted.contains("shenyu_exporter_restart_application 7.0"), "Exporter restart removed an application collector");
            assertTrue(restarted.contains("shenyu_exporter_restart_requests_total 3.0"), "Exporter restart removed the reporter counter");
            assertEquals(2.0, CollectorRegistry.defaultRegistry.getSampleValue(LabelNames.LOGGING_QUEUE_SIZE,
                    new String[]{"collector", "mode"}, new String[]{getClass().getName(), "single"}));
        } finally {
            service.stop();
            queue.unregister();
            CollectorRegistry.defaultRegistry.unregister(applicationGauge);
        }
    }

    private String scrape(final PrometheusMetricsService service) throws IOException {
        final URI endpoint = URI.create("http://127.0.0.1:" + service.getServer().getPort() + "/metrics");
        final URLConnection connection = endpoint.toURL().openConnection();
        connection.setConnectTimeout(2_000);
        connection.setReadTimeout(2_000);
        try (InputStream input = connection.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @AfterAll
    public static void close() {
        SERVICE.stop();
    }
}
