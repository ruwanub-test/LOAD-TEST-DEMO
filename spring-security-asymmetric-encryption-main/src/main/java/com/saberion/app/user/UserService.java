package com.saberion.app.user;

import org.springframework.security.core.userdetails.UserDetailsService;

import com.saberion.app.user.request.ChangePasswordRequest;
import com.saberion.app.user.request.ProfileUpdateRequest;

public interface UserService extends UserDetailsService {

    void updateProfileInfo(ProfileUpdateRequest request, String userId);

    void changePassword(ChangePasswordRequest request, String userId);

    void deactivateAccount(String userId);

    void reactivateAccount(String userId);

    void deleteAccount(String userId);
}
