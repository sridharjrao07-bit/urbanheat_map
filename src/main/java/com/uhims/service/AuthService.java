package com.uhims.service;
import com.uhims.dao.UserDAO;import com.uhims.model.User;import org.mindrot.jbcrypt.BCrypt;import java.sql.SQLException;import java.util.Optional;
public class AuthService {private final UserDAO dao;public AuthService(UserDAO d){dao=d;}public Optional<User> authenticate(String username,String password)throws SQLException{return dao.find(username).filter(u->"admin".equals(u.role())&&BCrypt.checkpw(password,u.passwordHash()));}}
