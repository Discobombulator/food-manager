package ru.foodmanager.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.stereotype.Component;
import ru.foodmanager.service.RajtigoClient;

import java.util.function.Supplier;

/** Checks the catalog-management permission in Rajtigo for every admin request. */
@Component
public final class RajtigoOperatorAuthorization implements AuthorizationManager<RequestAuthorizationContext> {
    private final RajtigoClient rajtigo;
    private final String permission;

    public RajtigoOperatorAuthorization(RajtigoClient rajtigo,
                                        @Value("${auth.rajtigo-operator-permission:food_manager.manage_catalog}")
                                        String permission) {
        this.rajtigo = rajtigo;
        this.permission = permission;
    }

    public boolean isOperator(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getCredentials() instanceof String token)) return false;
        return rajtigo.hasPermission(authentication.getName(), permission, token);
    }

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication,
                                       RequestAuthorizationContext context) {
        return new AuthorizationDecision(isOperator(authentication.get()));
    }
}
