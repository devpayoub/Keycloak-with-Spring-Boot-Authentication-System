package com.oauth.keycloak.springbootauth.config;

import org.keycloak.KeycloakPrincipal;
import org.keycloak.adapters.springsecurity.authentication.KeycloakAuthenticationProvider;
import org.keycloak.adapters.springsecurity.config.KeycloakWebSecurityConfigurerAdapter;
import org.keycloak.adapters.springsecurity.token.KeycloakAuthenticationToken;
import org.keycloak.representations.AccessToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.authentication.builders.AuthenticationManagerBuilder;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.authority.mapping.GrantedAuthoritiesMapper;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.web.authentication.session.RegisterSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;

import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Configuration
@EnableWebSecurity
@EnableGlobalMethodSecurity(prePostEnabled = true, securedEnabled = true, jsr250Enabled = true)
public class KeycloakSecurityConfig extends KeycloakWebSecurityConfigurerAdapter {

    @Override
    protected void configure(HttpSecurity http) throws Exception {
        super.configure(http);
        http
            .authorizeRequests()
            .antMatchers("/user/forgot-password").permitAll() // Allow forgot password
            .antMatchers("/user/reset-password").permitAll() // Allow forgot password
            .antMatchers("/public/**").permitAll()
                .antMatchers("/member/**").hasRole("MEMBER") // Use hasRole
                .antMatchers("/moderator/**").hasRole("MODERATOR")
                .antMatchers("/admin/**").hasRole("ADMIN")
                .antMatchers("/user/userinfo").authenticated()
                .anyRequest().permitAll()
            .and()
            .csrf().disable();
    }

    @Autowired
    public void configureGlobal(AuthenticationManagerBuilder auth) throws Exception {
        KeycloakAuthenticationProvider keycloakAuthenticationProvider = keycloakAuthenticationProvider();
        keycloakAuthenticationProvider.setGrantedAuthoritiesMapper(new CustomAuthorityMapper()); // Use CustomAuthorityMapper
        auth.authenticationProvider(keycloakAuthenticationProvider);
    }

    @Bean
    @Override
    protected SessionAuthenticationStrategy sessionAuthenticationStrategy() {
        return new RegisterSessionAuthenticationStrategy(new SessionRegistryImpl());
    }

    // Custom GrantedAuthoritiesMapper to map Keycloak roles to Spring Security authorities
    private static class CustomAuthorityMapper implements GrantedAuthoritiesMapper {
        private static final Logger LOG = LoggerFactory.getLogger(CustomAuthorityMapper.class);

        @Override
        public Collection<? extends GrantedAuthority> mapAuthorities(Collection<? extends GrantedAuthority> authorities) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication instanceof KeycloakAuthenticationToken) {
                KeycloakAuthenticationToken keycloakAuthenticationToken = (KeycloakAuthenticationToken) authentication;
                KeycloakPrincipal<?> principal = (KeycloakPrincipal<?>) keycloakAuthenticationToken.getPrincipal();
                AccessToken accessToken = principal.getKeycloakSecurityContext().getToken();

                // Get client-level roles for the "oauth2" client
                Map<String, AccessToken.Access> resourceAccess = accessToken.getResourceAccess();
                if (resourceAccess != null) {
                    AccessToken.Access oauth2ClientAccess = resourceAccess.get("oauth2");
                    if (oauth2ClientAccess != null) {
                        Set<String> clientRoles = oauth2ClientAccess.getRoles();
                        LOG.info("Client-level roles: {}", clientRoles); // Log client-level roles
                        return clientRoles.stream()
                            .map(role -> new SimpleGrantedAuthority("ROLE_" + role)) // Add "ROLE_" prefix
                            .collect(Collectors.toList());
                    }
                }
            }

            // Fallback to default authorities if no client-level roles are found
            LOG.info("No client-level roles found. Using default authorities: {}", authorities);
            return authorities;
        }
    }
}