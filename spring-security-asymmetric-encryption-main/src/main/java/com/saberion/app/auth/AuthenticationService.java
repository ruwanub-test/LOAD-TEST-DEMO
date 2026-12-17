package com.saberion.app.auth;

import com.saberion.app.auth.request.AuthenticationRequest;
import com.saberion.app.auth.request.RefreshRequest;
import com.saberion.app.auth.request.RegistrationRequest;
import com.saberion.app.auth.response.AuthenticationResponse;

public interface AuthenticationService {

    AuthenticationResponse login(AuthenticationRequest request);

    void register(RegistrationRequest request);

    AuthenticationResponse refreshToken(RefreshRequest req);
}
