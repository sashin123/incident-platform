package io.github.sashin123.incident.servicenow;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

public final class ServiceNowRestClientFactory {

    private ServiceNowRestClientFactory(){}

    public static RestClient create(String baseUrl, String username, String password, Duration connectTimeout, Duration readTimeout){
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout
        );

        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory);

        if(username != null && password != null){
            builder.defaultHeaders(httpHeaders -> httpHeaders.setBasicAuth(username, password));
        }
        return builder.build();
    }
}
