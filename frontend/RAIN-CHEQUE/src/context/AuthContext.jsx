import { createContext, useContext, useState, useEffect, useCallback, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { setupInterceptors } from '../services/api';
import { migrateUserCache, writeCachedUser } from '../utils/userCache';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [token, setToken] = useState(() => localStorage.getItem('token'));
  // Migrates any older cache entry (strips phone etc.) on load.
  const [user, setUser] = useState(() => migrateUserCache());
  const navigate = useNavigate();
  const redirectPathRef = useRef(null);

  const isAuthenticated = !!token;

  const logout = useCallback(() => {
    setToken(null);
    setUser(null);
    localStorage.removeItem('token');
    localStorage.removeItem('user');
    navigate('/login');
  }, [navigate]);

  const login = useCallback((newToken, newUser) => {
    setToken(newToken);
    localStorage.setItem('token', newToken);
    setUser(writeCachedUser(newUser));

    const savedPath = redirectPathRef.current || sessionStorage.getItem('redirectPath');
    sessionStorage.removeItem('redirectPath');
    redirectPathRef.current = null;
    navigate(savedPath || '/dashboard');
  }, [navigate]);

  const setRedirectPath = useCallback((path) => {
    redirectPathRef.current = path;
    sessionStorage.setItem('redirectPath', path);
  }, []);

  // Set up Axios interceptor to call logout on 401
  useEffect(() => {
    setupInterceptors(logout);
  }, [logout]);

  const value = {
    token,
    user,
    isAuthenticated,
    login,
    logout,
    setRedirectPath,
  };

  return (
    <AuthContext.Provider value={value}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}

export default AuthContext;
