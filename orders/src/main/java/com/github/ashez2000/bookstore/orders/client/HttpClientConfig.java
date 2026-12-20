package com.github.ashez2000.bookstore.orders.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.support.RestClientAdapter;
import org.springframework.web.service.invoker.HttpServiceProxyFactory;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class HttpClientConfig {

    @Bean
    RestClient booksRestClient(RestClient.Builder builder,
                               ServiceTokenProvider tokens,
                               @Value("${books.url}") String url,
                               @Value("${http.connect-timeout}") Duration connectTimeout,
                               @Value("${http.read-timeout}") Duration readTimeout) {
        return withServiceToken(restClient(builder, url, connectTimeout, readTimeout), tokens);
    }

    @Bean
    RestClient paymentsRestClient(RestClient.Builder builder,
                                  ServiceTokenProvider tokens,
                                  @Value("${payments.url}") String url,
                                  @Value("${http.connect-timeout}") Duration connectTimeout,
                                  @Value("${http.read-timeout}") Duration readTimeout) {
        return withServiceToken(restClient(builder, url, connectTimeout, readTimeout), tokens);
    }

    @Bean
    BooksClient booksClient(RestClient booksRestClient) {
        return proxy(booksRestClient, BooksClient.class);
    }

    @Bean
    PaymentsClient paymentsClient(RestClient paymentsRestClient) {
        return proxy(paymentsRestClient, PaymentsClient.class);
    }

    /** Attaches the service token to every call. Keeps the tracing interceptor already on the client. */
    private static RestClient withServiceToken(RestClient client, ServiceTokenProvider tokens) {
        return client.mutate()
                .requestInterceptor((request, body, execution) -> {
                    request.getHeaders().setBearerAuth(tokens.getToken());
                    return execution.execute(request, body);
                })
                .build();
    }

    // The injected builder carries Boot's tracing interceptor; clone it so each client is independent.
    static RestClient restClient(RestClient.Builder builder, String baseUrl, Duration connectTimeout, Duration readTimeout) {
        var httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build();
        var factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(readTimeout);
        return builder.clone().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public static <T> T proxy(RestClient restClient, Class<T> type) {
        return HttpServiceProxyFactory.builderFor(RestClientAdapter.create(restClient))
                .build()
                .createClient(type);
    }
}
