package com.chat.demo.service.auth;
import java.util.Collection;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import com.chat.demo.model.User;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CustomUserDetails implements UserDetails {

	    private final User user;

	    public CustomUserDetails(User user) {
	        this.user = user;
	    }

	   /*
	    @Override
	    public Collection<? extends GrantedAuthority> getAuthorities() {
	        return user.getRoles().stream()
	                .flatMap(role -> role.getPermissions().stream())
	                .map(permission -> new SimpleGrantedAuthority(permission.getName()))
	                .toList();
	    }
*/
	    
	    
	/**
	 * 
	 * Cada rol genera múltiples authorities: una para el rol en sí y una por cada permiso del rol. Imaginá este escenario:

Usuario tiene:
  - Rol ADMIN
      - Permiso: USER_CREATE
      - Permiso: USER_DELETE
  - Rol EDITOR
      - Permiso: POST_EDIT

Con map, cada rol devolvería un Stream<SimpleGrantedAuthority>, y el resultado sería un Stream<Stream<SimpleGrantedAuthority>> — un stream anidado, que no es lo que querés.

Con flatMap, cada rol devuelve un stream de authorities y los aplana todos en un solo stream. El resultado final es:

ROLE_ADMIN, USER_CREATE, USER_DELETE, ROLE_EDITOR, POST_EDIT

Todo en una sola lista plana, que es exactamente lo que Spring Security espera recibir de getAuthorities().
	 * 
	 * */    
	    
	   
	    @Override
	    public Collection<? extends GrantedAuthority> getAuthorities() {
	        return user.getRoles().stream()
	                .flatMap(role -> {
	                    var roleAuthority =
	                            java.util.stream.Stream.of(
	                                    new SimpleGrantedAuthority("ROLE_" + role.getName())
	                            );

	                    var permissionAuthorities = role.getPermissions().stream()
	                            .map(permission ->
	                                    new SimpleGrantedAuthority(permission.getName()));

	                    return java.util.stream.Stream.concat(
	                            roleAuthority,
	                            permissionAuthorities
	                    );
	                })
	                .toList();
	    }
	    
	    
	    @Override
	    public String getPassword() {
	        return user.getPassword() != null ? user.getPassword() : "";
	    }
	    

	    @Override
	    public String getUsername() {
	        return user.getUserName();
	    }

	    
	    @Override
	    public boolean isAccountNonExpired() {
	    	return Boolean.TRUE.equals(user.getAccountNonExpired());
	    }
	    
	    //{ return true; }

	    @Override
	    public boolean isAccountNonLocked(){
	    	 return Boolean.TRUE.equals(user.getAccountNonLocked());
	    	
	    }
	    //{ return true; }

	    @Override
	    public boolean isCredentialsNonExpired() {
	    	return Boolean.TRUE.equals(user.getCredentialsNonExpired());
	    }
	    //{ return true; }

	    @Override
	    public boolean isEnabled() { return Boolean.TRUE.equals(user.getEnabled()); }

	   
	}



