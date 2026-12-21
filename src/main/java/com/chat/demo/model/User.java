package com.chat.demo.model;
import jakarta.persistence.*;
import lombok.*;

import org.hibernate.annotations.ColumnDefault;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
@Entity
@Table(name = "users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder

public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String userName;

    @Column(nullable = false)
    private String lastName;

    @Column(unique = true, nullable = false)
    private String email;

    @Column(nullable = true)
    private String password;

    @Column(nullable = false)
    private Boolean enabled ;
    

@Builder.Default
    @Column (nullable = false)
    @ColumnDefault("true")
    private Boolean accountNonLocked = true;
    

@Builder.Default
    @Column (nullable = false)
    @ColumnDefault("true")
    private Boolean accountNonExpired = true;

    @Builder.Default
    @Column (nullable = false)
    @ColumnDefault("true")
    private Boolean credentialsNonExpired = true;
    
    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @ColumnDefault("'LOCAL'")
    private AuthProvider authProvider = AuthProvider.LOCAL;

    private String googleId;
    
    @Builder.Default
    @Column(nullable = false)
    @ColumnDefault("false")
    private Boolean twoFactorEnabled = false;
    
    private String twoFactorSecret;
    
    
    
    
    
    
    
    
    @ManyToOne
    @JoinColumn(name = "organization_id")
    private Organization organization;
    @ManyToOne
    @JoinColumn(name = "area_id")
    private Area area;
    
    private Date createdAt;
    private Date updatedAt;
    


    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(
            name = "users_roles",
            joinColumns = @JoinColumn(name = "user_id"),
            inverseJoinColumns = @JoinColumn(name = "role_id")
    )
    private Set<Role> roles = new HashSet<>();
    @OneToMany(mappedBy = "user")
    private List<Conversation> conversations;
}
