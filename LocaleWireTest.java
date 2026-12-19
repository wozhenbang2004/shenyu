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

package org.apache.shenyu.sdk.spring.cookiewire;

import com.sun.net.httpserver.HttpServer;
import org.apache.shenyu.registry.api.config.RegisterConfig;
import org.apache.shenyu.sdk.core.client.ShenyuSdkClient;
import org.apache.shenyu.sdk.httpclient.HttpShenyuSdkClient;
import org.apache.shenyu.sdk.okhttp.OkHttpShenyuSdkClient;
import org.apache.shenyu.sdk.spring.EnableShenyuClients;
import org.apache.shenyu.sdk.spring.ShenyuClient;
import org.apache.shenyu.sdk.spring.annotation.CookieValueParameterProcessor;
import org.apache.shenyu.sdk.spring.support.SpringMvcContract;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.CookieValue;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LocaleWireTest {

    @ParameterizedTest
    @ValueSource(strings = {"apache", "okhttp"})
    void sendsOnlySuppliedPreferences(final String transport) throws Exception {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/items", exchange -> {
            try {
                final String locale = exchange.getRequestHeaders().getFirst("Cookie");
                final byte[] body = (java.util.Objects.isNull(locale) ? "absent" : locale).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=UTF-8");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try (ShenyuSdkClient sdkClient = "apache".equals(transport) ? new HttpShenyuSdkClient() : new OkHttpShenyuSdkClient();
                AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            final String address = "127.0.0.1:" + server.getAddress().getPort();
            context.getEnvironment().getPropertySources().addFirst(
                    new MapPropertySource("sdk-query-test", Map.of("sdk.query.test.url", "http://" + address)));
            final RegisterConfig config = new RegisterConfig();
            config.setServerLists(address);
            config.setProps(new Properties());
            sdkClient.init(config, List.of(), null);
            context.getBeanFactory().registerSingleton("shenyuSdkClient", sdkClient);
            context.register(ClientConfiguration.class, SpringMvcContract.class, CookieValueParameterProcessor.class);
            context.refresh();
            final ItemsClient client = context.getBean(ItemsClient.class);
            final String optional = client.language(null);
            final String fallback = client.fallback(null);
            final String explicit = client.language("null");
            final String empty = client.language("");
            final String supplied = client.language("fr");
            final String required = client.required(null);
            System.out.printf("transport=%s optional=%s defaulted=%s explicit=%s empty=%s supplied=%s required=%s%n",
                    transport, optional, fallback, explicit, empty, supplied, required);
            assertAll(
                    () -> assertEquals("absent", optional),
                    () -> assertEquals("absent", fallback),
                    () -> assertEquals("locale=null", explicit),
                    () -> assertEquals("locale=", empty),
                    () -> assertEquals("locale=fr", supplied),
                    () -> assertEquals("locale=null", required));
        } finally {
            server.stop(0);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableShenyuClients(basePackageClasses = ItemsClient.class)
    static class ClientConfiguration {
    }

    @ShenyuClient(name = "items-client", url = "${sdk.query.test.url}")
    public interface ItemsClient {

        @GetMapping("/items")
        String language(@CookieValue(value = "locale", required = false) String language);

        @GetMapping("/items")
        String fallback(@CookieValue(name = "locale", defaultValue = "en") String language);

        @GetMapping("/items")
        String required(@CookieValue("locale") String language);
    }
}
