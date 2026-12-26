package com.make_profile.service.impl.login;

import java.util.Locale;
import com.make_profile.configuration.PasswordEncryptor;
import com.make_profile.dto.login.LoginDto;
import com.make_profile.dto.user.UserDto;
import com.make_profile.entity.user.UserEntity;
import com.make_profile.exception.MakeProfileException;
import com.make_profile.repository.user.UserRepository;
import com.make_profile.service.login.LoginService;
import com.make_profile.utility.CommonConstants;
import org.modelmapper.ModelMapper;
import org.springframework.stereotype.Service;

@Service
public class LoginServiceImpl implements LoginService {
    private final UserRepository users;
    private final ModelMapper mapper;
    private final PasswordEncryptor passwords;

    public LoginServiceImpl(UserRepository users, ModelMapper mapper, PasswordEncryptor passwords) {
        this.users = users;
        this.mapper = mapper;
        this.passwords = passwords;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public UserDto userLogin(LoginDto credentials) throws MakeProfileException {
        String password = credentials.getPassword();
        UserEntity user = null;
        if (credentials.getMobileNumber() != null) {
            user = users.findByMobileNumber(credentials.getMobileNumber());
        } else if (credentials.getUserName() != null) {
            String login = credentials.getUserName().strip().toLowerCase(Locale.ROOT);
            user = users.findByUserName(login);
            if (user == null) user = users.findByEmail(login);
        }
        if (user == null || "google".equals(user.getSignInAccess()) || password == null
                || user.getPassword() == null || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new MakeProfileException(CommonConstants.MP_0005);
        }
        String stored = user.getPassword();
        boolean legacy = passwords.isLegacy(stored);
        if (!(legacy ? passwords.matchesLegacy(password, stored) : passwords.matches(password, stored))) {
            throw new MakeProfileException(CommonConstants.MP_0005);
        }
        if (legacy) users.upgradePassword(user.getId(), stored, passwords.encode(password));
        UserDto result = mapper.map(user, UserDto.class);
        result.setPassword(null);
        return result;
    }
}
