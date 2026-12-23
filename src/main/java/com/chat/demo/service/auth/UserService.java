package com.chat.demo.service.auth;

import java.util.List;
import java.util.Optional;
import com.chat.demo.dto.AdminUpdateUserRequest;
import com.chat.demo.dto.ChangePasswordRequest;
import com.chat.demo.dto.UpdateProfileRequest;
import com.chat.demo.dto.UserRequest;
import com.chat.demo.model.User;



public interface UserService {
	 User createUser(UserRequest request);

	    List<User> getAllUsers();

	    List<User> getUsersByOrganization(Long organizationId);

	    List<User> getUsersByArea(Long areaId);

	    Optional<User> getUserById(Long id);

	    void deleteUser(Long id);
	    // Edición desde el panel de Sistemas. Los campos opcionales del request en null no se tocan.
	    void updateUser(Long id, AdminUpdateUserRequest request);

	    // false corta el acceso en el acto: JwtFilter rechaza también los tokens ya emitidos.
	    User setEnabled(Long id, boolean enabled);

	    User updateProfile(Long id, UpdateProfileRequest request);
	    void changePassword(Long id, ChangePasswordRequest request);
}
