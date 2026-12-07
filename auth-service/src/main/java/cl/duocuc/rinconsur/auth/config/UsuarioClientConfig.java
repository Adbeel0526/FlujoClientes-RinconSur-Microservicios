package cl.duocuc.rinconsur.auth.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
public class UsuarioClientConfig {

    @Bean
    ThreadPoolTaskExecutor recuperacionExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(30);
        executor.setThreadNamePrefix("recuperacion-");
        return executor;
    }

    @Bean
    @LoadBalanced
    WebClient.Builder clienteInterno() {
        return WebClient
                .builder()
                .clientConnector(new JdkClientHttpConnector(
                        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()));
    }
}
