package kr.spotly.visitor.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class VisitorWebSecurity {
    @Bean
    SecurityFilterChain visitorAuthRoutes(HttpSecurity http, ObjectProvider<JwtDecoder> decoders) throws Exception {
        http.securityMatcher("/api/auth/**","/api/member/**","/api/operator/**")
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .csrf(AbstractHttpConfigurer::disable);
        var decoder = decoders.getIfAvailable();
        if (decoder == null) {
            http.authorizeHttpRequests(r -> r.anyRequest().denyAll());
        } else {
            http.authorizeHttpRequests(r -> r
                    .requestMatchers(HttpMethod.POST, "/api/auth/signup", "/api/auth/login").permitAll()
                    .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                    .requestMatchers("/api/member/**","/api/operator/**").authenticated()
                    .anyRequest().denyAll())
                    .oauth2ResourceServer(r -> r.jwt(j -> j.decoder(decoder)));
        }
        return http.build();
    }
}
