package com.make_profile.service.impl.forgotpassword;

import java.time.LocalDateTime;

import java.util.*;

import com.make_profile.dto.password.UpdateUserPasswordDto;
import com.make_profile.entity.password.UpdateUserPasswordEntity;
import com.make_profile.repository.password.UpdateUserPasswordRepository;
import org.modelmapper.ModelMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.ui.freemarker.FreeMarkerTemplateUtils;

import com.make_profile.configuration.PasswordEncryptor;
import com.make_profile.dto.EmailDto;
import com.make_profile.dto.password.PasswordResetTokenDto;
import com.make_profile.entity.password.PasswordResetTokenEntity;
import com.make_profile.entity.user.UserEntity;
import com.make_profile.exception.MakeProfileException;
import com.make_profile.repository.password.PasswordResetTokenRepository;
import com.make_profile.repository.user.UserRepository;
import com.make_profile.service.forgotpassword.ForgotPasswordService;
import com.make_profile.service.password.EmailService;
import com.make_profile.utility.CommonUtils;

import freemarker.template.Configuration;
import freemarker.template.Template;
import jakarta.servlet.http.HttpServletRequest;

@Service
public class ForgotPasswordServiceImpl implements ForgotPasswordService {

    private static final Logger logger = LoggerFactory.getLogger(ForgotPasswordServiceImpl.class);

    @Autowired
    Configuration configuration;

    @Autowired
    UserRepository userRepository;

    @Autowired
    CommonUtils commonUtils;

    @Autowired
    PasswordEncryptor passwordEncoder;

    @Autowired
    PasswordResetTokenRepository passwordResetTokenRepository;

    @Autowired
    EmailService emailService;

    @Autowired
    ModelMapper modelMapper;

    @Autowired
    UpdateUserPasswordRepository updateUserPasswordRepository;

    @Override
    public PasswordResetTokenDto sendPasswordResetToken(PasswordResetTokenDto passwordResetTokenDto, HttpServletRequest request) throws Exception {
        logger.debug("Service :: sendPasswordResetToken :: Entered");

        PasswordResetTokenDto resetTokenDto = null;
        EmailDto emailDto = new EmailDto();
        List<String> toAddressList = new ArrayList<>();
        List<String> ccAddressList = new ArrayList<>();
        Map<String, String> variables = new HashMap<>();
        Template template = null;
        try {

            UserEntity userEntity = userRepository.findByEmail(passwordResetTokenDto.getEmail());

            if (Objects.isNull(userEntity)) {
                throw new MakeProfileException("User not found");
            }
            var previous = passwordResetTokenRepository.findLastUserId(userEntity.getId());
            if (previous != null && previous.getExpiryDate().isAfter(LocalDateTime.now().plusMinutes(9))) {
                resetTokenDto = new PasswordResetTokenDto();
                resetTokenDto.setExpiryDate(previous.getExpiryDate());
                return resetTokenDto;
            }
            String otp = String.format("%06d", 100_000 + new java.security.SecureRandom().nextInt(900_000));
            PasswordResetTokenEntity passwordResetTokenEntity = new PasswordResetTokenEntity();
            passwordResetTokenEntity.setOtp(passwordEncoder.encode(otp));
            passwordResetTokenEntity.setExpiryDate(LocalDateTime.now().plusMinutes(10));
            passwordResetTokenEntity.setUserId(userEntity);
            passwordResetTokenRepository.save(passwordResetTokenEntity);

            variables.put("recipientName", userEntity.getName());
            variables.put("otp", otp);

            template = configuration.getTemplate("reset_password_mail.ftl");

            String htmlBody = FreeMarkerTemplateUtils.processTemplateIntoString(template, variables);

            toAddressList.add(userEntity.getEmail());
            emailDto.setToAddressList(toAddressList);
            emailDto.setCcList(ccAddressList);
            emailDto.setSubject("Make Profiles - Reset Password");
            emailDto.setMessage(htmlBody);
            emailService.sendEmail(emailDto);

            resetTokenDto = new PasswordResetTokenDto();
            resetTokenDto.setExpiryDate(passwordResetTokenEntity.getExpiryDate());
            otp = null;
        } catch (Exception e) {
            logger.error("Service :: sendPasswordResetToken :: Exception :: " + e.getMessage());
        }
        logger.debug("Service :: sendPasswordResetToken :: Exited");
        return resetTokenDto;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public boolean verifyOtp(PasswordResetTokenDto passwordResetTokenDto) {
        UserEntity user = userRepository.findByEmail(passwordResetTokenDto.getEmail());
        return checkOtp(user, passwordResetTokenDto.getOtp()) != null;
    }

    private PasswordResetTokenEntity checkOtp(UserEntity user, String supplied) {
        if (user == null || supplied == null || !supplied.matches("[0-9]{6}")) return null;
        var token = passwordResetTokenRepository.findLastUserId(user.getId());
        if (token == null || passwordResetTokenRepository.claimAttempt(token.getId()) != 1) return null;
        return passwordEncoder.matches(supplied, token.getOtp()) ? token : null;
    }


    @Override

    @org.springframework.transaction.annotation.Transactional
    public boolean updatPassword(PasswordResetTokenDto passwordResetTokenDto) {
        logger.debug("Service :: updatPassword :: Entered");

        boolean status = false;
        try {
            UserEntity userEntity = userRepository.findByEmail(passwordResetTokenDto.getEmail());

            if (userEntity != null && passwordResetTokenDto.getPassword() != null
                    && passwordResetTokenDto.getPassword().length() >= 8
                    && passwordResetTokenDto.getPassword().getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 72) {
                var token = checkOtp(userEntity, passwordResetTokenDto.getOtp());
                if (token == null || passwordResetTokenRepository.consumeLatest(userEntity.getId(), token.getOtp(),
                        LocalDateTime.now()) != 1) return false;
                userEntity.setPassword(passwordEncoder.encryptPassword(passwordResetTokenDto.getPassword()));
                userRepository.save(userEntity);
                status = true;
            }
        } catch (Exception e) {
            logger.error("Service :: updatPassword :: Exception :: " + e.getMessage());
        }
        logger.debug("Service :: updatPassword :: Exited");
        return status;
    }

    @Override
    public boolean sendCredentialsToUserMail(Long userId) {
        return false;
    }


    @Override
    public boolean updateUserPassword(UpdateUserPasswordDto updateUserPasswordDto) {
        return false;
    }
}
