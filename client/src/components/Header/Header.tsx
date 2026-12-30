import { adminGroups } from '../../layouts/adminNavigation';
import './Notifications.css';
import { useGlassNav } from './useGlassNav';
import React, { useState, useEffect, useRef } from 'react';
import { Link, NavLink, useNavigate, useLocation } from 'react-router-dom';
import { useAuth, type Notification } from '../../store/AuthContext';
import { ArrowLeft, LogOut, User, LayoutDashboard, Menu as MenuIcon, X as XIcon, Heart, ChevronDown, Bell, Sun, Moon, CheckCheck, Trash2 } from 'lucide-react';
import { BACKEND_ORIGIN } from '../../apis/axiosClient';

export const Header: React.FC = () => {
  'use memo';
  const { user, logout, notifications, unreadCount, markAsRead, markAllAsRead, deleteNotification } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  
  const [theme, setTheme] = useState(localStorage.getItem('theme') || 'light');
  const [userDropdownOpen, setUserDropdownOpen] = useState(false);
  const [notiOpen, setNotiOpen] = useState(false);
  const [mobileMenuOpen, setMobileMenuOpen] = useState(false);
  const [scrolled, setScrolled] = useState(false);
  const [avatarError, setAvatarError] = useState(false);
  
  const dropdownRef = useRef<HTMLDivElement>(null);
  const notiRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    setAvatarError(false);
  }, [user?.avatar]);

  // Bật tắt giao diện sáng/tối
  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    localStorage.setItem('theme', theme);
  }, [theme]);

  // Hiệu ứng đổ bóng khi cuộn trang
  useEffect(() => {
    const handleScroll = () => {
      setScrolled(window.scrollY > 10);
    };
    window.addEventListener('scroll', handleScroll, { passive: true });
    return () => window.removeEventListener('scroll', handleScroll);
  }, []);

  // Đóng menu khi click ra ngoài
  useEffect(() => {
    const handleClickOutside = (event: MouseEvent) => {
      if (dropdownRef.current && !dropdownRef.current.contains(event.target as Node)) {
        setUserDropdownOpen(false);
      }
      if (notiRef.current && !notiRef.current.contains(event.target as Node)) {
        setNotiOpen(false);
      }
    };
    document.addEventListener('mousedown', handleClickOutside);
    return () => document.removeEventListener('mousedown', handleClickOutside);
  }, []);

  // Đóng menu mobile khi chuyển trang
  useEffect(() => {
    setMobileMenuOpen(false);
  }, [navigate]);

  const handleNotificationClick = async (noti: Notification) => {
    if (!noti.isRead) {
      await markAsRead(noti.id);
    }
    if (noti.link) {
      setNotiOpen(false);
      navigate(noti.link);
    }
  };

  const getPortalLink = () => {
    if (!user) return '/';
    if (user.role === 'ADMIN') return '/admin/dashboard';
    if (user.role === 'LANDLORD') return '/landlord/dashboard';
    return '/tenant/dashboard';
  };

  const isPortal = location.pathname?.startsWith('/admin') || 
                   location.pathname?.startsWith('/landlord') || 
                   location.pathname?.startsWith('/tenant');

  const path = location.pathname;
  const group = adminGroups.find(g=>g.items.some(item=>location.pathname === '/admin/'+item.path));
  const current = group?.items.find(item=>location.pathname === '/admin/'+item.path);
  const adminHeader = user?.role === 'ADMIN' && isPortal;
  const glassNav = useGlassNav(path, adminHeader);
  const isDetail = /^\/rooms\/[^/]+$/.test(path);
  const contextualHeader = path === '/' || path === '/rooms' || isDetail || path === '/tenant/requests' || path === '/landlord/dashboard';

  return (
    <>
      {contextualHeader && (
        <header className="context-mobile-header">
          {path === '/' ? (
            <><Link className="navbar-brand" to="/"><img src="/trozi-logo.png" alt="Trozi" className="trozi-mobile-logo" /><span className="trozi-mobile-slogan">Tìm trọ khó, có Trozi</span></Link>
              <nav><Link to={user?.role === 'LANDLORD' ? '/landlord/dashboard' : '/register/landlord'}>Đăng tin</Link><Link to={user ? '/' + user.role.toLowerCase() + '/profile' : '/login'}>{user ? 'Cài đặt' : 'Đăng nhập'}</Link></nav></>
          ) : isDetail || path === '/rooms' ? (
            <><Link aria-label="Quay lại" to={isDetail ? '/rooms' + location.search : '/'}><ArrowLeft size={20}/></Link>
              <strong>{isDetail ? 'Chi tiết phòng' : new URLSearchParams(location.search).get('search') || 'Tìm phòng trọ'}</strong><Link to={user ? '/' + user.role.toLowerCase() + '/profile' : '/login'}>{user ? 'Cài đặt' : 'Đăng nhập'}</Link></>
          ) : (
            <><strong>{path === '/tenant/requests' ? 'Yêu cầu của tôi' : 'Chủ trọ • ' + (user?.fullName || '')}</strong>
              <Link to={path === '/tenant/requests' ? '/rooms' : user?.ekycStatus === 'VERIFIED' ? '/landlord/rooms/new' : '/landlord/profile'}>{path === '/tenant/requests' ? 'Tìm phòng' : 'Thêm phòng'}</Link></>
          )}
        </header>
      )}
      <nav className={`navbar${adminHeader ? ' admin-header' : ''}${!isPortal ? ' navbar-public' : ''}${scrolled && !isPortal ? ' scrolled' : ''}${isPortal ? ' transparent' : ''}`}>
        <div className={adminHeader ? 'admin-header-left' : undefined} style={!adminHeader ? { display: 'contents' } : undefined}>
          <Link to={adminHeader ? '/admin/dashboard' : '/'} className="navbar-brand trozi-navbar-brand" aria-label="Trozi - Tìm trọ khó, có Trozi">
            <img src="/trozi-logo.png" alt="Trozi" className="trozi-header-logo" />
            {!isPortal && (
              <span className="trozi-brand-slogan">
                Tìm trọ khó, có <strong>Trozi</strong>
              </span>
            )}
          </Link>
          {adminHeader && <span className="admin-crumb" aria-label="Đường dẫn"><span>{group?.label}</span><span aria-hidden="true">/</span><strong aria-current="page">{current?.label}</strong></span>}
        </div>

        <div className="navbar-body">
          {!adminHeader && <ul ref={glassNav} className={`nav-links ${mobileMenuOpen ? 'mobile-open' : ''}`}>
            {path === '/' || (!user && (path === '/rooms' || isDetail)) ? <>
              <li><NavLink className="nav-link" end to="/">Trang chủ</NavLink></li>
              <li><NavLink className="nav-link" to="/rooms">Tìm phòng</NavLink></li>
              <li><Link className="nav-link" to={!user ? '/register/landlord' : user.role === 'LANDLORD' ? '/landlord/rooms/new' : getPortalLink()}>Đăng phòng</Link></li>
              <li><a className="nav-link" href="/#cam-nang">Cẩm nang</a></li>
            </> : <>            <li><NavLink className="nav-link" to="/rooms">Tìm phòng</NavLink></li>
            {(!user || user.role === 'TENANT') && <li><Link className="nav-link" to={user ? '/tenant/requests' : '/login'}>Yêu cầu đã gửi</Link></li>}
            {(!user || user.role === 'LANDLORD') && <li><Link className="nav-link" to={user ? '/landlord/dashboard' : '/register/landlord'}>Dành cho chủ trọ</Link></li>}
            </>}
          </ul>}

          <div className="nav-actions">
            {adminHeader && (
              <a className="admin-home-link" href="/" target="_blank" rel="noopener noreferrer" title="Mở Trang chủ ở tab mới">
                <span>Xem trang chủ</span> ↗
              </a>
            )}


            {/* Theme Toggle */}
            <button 
              onClick={() => setTheme(theme === 'light' ? 'dark' : 'light')} 
              className="btn-icon"
              title="Đổi giao diện"
              style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', width: '36px', height: '36px', background: 'none', border: '1.5px solid var(--border-color)', borderRadius: 'var(--radius-md)', cursor: 'pointer', color: 'var(--text-main)', transition: 'all 150ms ease' }}
            >
              {theme === 'light' ? <Moon size={17} /> : <Sun size={17} />}
            </button>

            {user ? (
              <>
                {/* Notifications */}
                <div className="user-menu-container" ref={notiRef} onKeyDown={event => {
                  if (event.key === 'Escape' && notiOpen) {
                    setNotiOpen(false);
                    event.currentTarget.querySelector('button')?.focus();
                  }
                }}>
                  <button 
                    onClick={() => setNotiOpen(!notiOpen)} 
                    className="btn-icon"
                    style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', width: '36px', height: '36px', background: 'none', border: '1.5px solid var(--border-color)', borderRadius: 'var(--radius-md)', cursor: 'pointer', color: 'var(--text-main)', position: 'relative', transition: 'all 150ms ease' }}
                    title="Thông báo"
                    aria-expanded={notiOpen}
                    aria-controls={notiOpen ? 'header-notices' : undefined}
                  >
                    <Bell size={17} />
                    {unreadCount > 0 && (
                      <span style={{
                        position: 'absolute',
                        top: '-5px',
                        right: '-5px',
                        background: 'var(--danger)',
                        color: 'white',
                        fontSize: '10px',
                        minWidth: '18px',
                        height: '18px',
                        padding: '0 4px',
                        borderRadius: 'var(--radius-full)',
                        fontWeight: 700,
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        lineHeight: 1,
                      }}>
                        {unreadCount}
                      </span>
                    )}
                  </button>

                  {notiOpen && (
                    <section className="notice-panel" id="header-notices" aria-label="Thông báo">
                      <div className="notice-heading">
                        <strong>Thông báo</strong>
                        {unreadCount > 0 && <button onClick={markAllAsRead}>
                          <CheckCheck size={16}/> Đọc tất cả
                        </button>}
                      </div>
                      <div className="notice-list">
                        {!notifications.length && <p className="notice-empty">Bạn chưa có thông báo nào.</p>}
                        {notifications.map(noti => (
                          <article className="notice-item" key={noti.id} data-unread={!noti.isRead}>
                            <button className="notice-open" onClick={() => handleNotificationClick(noti)}>
                              <strong>{!noti.isRead && <i aria-label="Chưa đọc" role="img"/>}{noti.title}</strong>
                              <span>{noti.content}</span>
                              <time dateTime={noti.createdAt}>{new Date(noti.createdAt).toLocaleDateString('vi-VN')}</time>
                            </button>
                            <button className="notice-delete" aria-label={'Xóa thông báo ' + noti.title}
                              title="Xóa thông báo" onClick={() => deleteNotification(noti.id)}>
                              <Trash2 size={15}/>
                            </button>
                          </article>
                        ))}
                      </div>
                    </section>
                  )}
                </div>

                {/* User Avatar Menu Dropdown */}
                <div className="user-menu-container" ref={dropdownRef}>
                  <button onClick={() => setUserDropdownOpen(!userDropdownOpen)} className="user-avatar-btn">
                    {user.avatar && !avatarError ? (
                      <img 
                        key={user.avatar}
                        src={user.avatar.startsWith('http://') ? user.avatar.replace('http://', 'https://') : (user.avatar.startsWith('http') ? user.avatar : `${BACKEND_ORIGIN}${user.avatar}`)} 
                        className="avatar" 
                        alt={user.fullName}
                        onError={() => setAvatarError(true)}
                      />
                    ) : (
                      <div className="avatar" style={{ display: 'flex', alignItems: 'center', justifyContent: 'center', fontWeight: 800, color: 'var(--primary)', fontSize: '0.85rem' }}>
                        {user.fullName?.substring(0, 1).toUpperCase() || 'U'}
                      </div>
                    )}
                    <ChevronDown size={14} style={{ color: 'var(--text-muted)' }} />
                  </button>

                  {userDropdownOpen && (
                    <div className="user-dropdown">
                      <div className="dropdown-header">
                        <div className="dropdown-name">{user.fullName}</div>
                        <div className="dropdown-email">{user.email}</div>
                        <div style={{
                          marginTop: '0.375rem',
                          fontSize: '0.65rem',
                          padding: '2px 8px',
                          background: 'var(--primary-light)',
                          color: 'var(--primary)',
                          borderRadius: 'var(--radius-full)',
                          display: 'inline-block',
                          fontWeight: 700,
                          textTransform: 'uppercase',
                          letterSpacing: '0.04em',
                        }}>
                          {user.role === 'ADMIN' ? 'Quản trị viên' : user.role === 'LANDLORD' ? 'Chủ cho thuê' : 'Người thuê trọ'}
                        </div>
                      </div>
                      
                      <button onClick={() => { navigate(getPortalLink()); setUserDropdownOpen(false); }} className="dropdown-item">
                        <LayoutDashboard size={16} /> Dashboard
                      </button>
                      
                      {user.role === 'TENANT' && (
                        <button onClick={() => { navigate('/tenant/favorites'); setUserDropdownOpen(false); }} className="dropdown-item">
                          <Heart size={16} /> Phòng yêu thích
                        </button>
                      )}
                      
                      <button onClick={() => { navigate(user.role === 'ADMIN' ? '/admin/profile' : user.role === 'LANDLORD' ? '/landlord/profile' : '/tenant/profile'); setUserDropdownOpen(false); }} className="dropdown-item">
                        <User size={16} /> Cài đặt
                      </button>
                      
                      <div style={{ borderTop: '1px solid var(--border-light)', margin: '0.25rem 0' }} />
                      
                      <button onClick={() => { logout(); setUserDropdownOpen(false); }} className="dropdown-item danger">
                        <LogOut size={16} /> Đăng xuất
                      </button>
                    </div>
                  )}
                </div>
              </>
            ) : (
              <>
                <Link to="/login" className="btn btn-outline btn-sm">Đăng nhập</Link>
                <Link to="/register" className="btn btn-primary btn-sm">Đăng ký</Link>
              </>
            )}

            {/* Mobile menu toggle */}
            {!adminHeader && <button 
              className="mobile-menu-btn"
              onClick={() => setMobileMenuOpen(!mobileMenuOpen)}
              aria-label="Menu"
            >
              {mobileMenuOpen ? <XIcon size={22} /> : <MenuIcon size={22} />}
            </button>}
          </div>
        </div>
      </nav>

      {/* Mobile Navigation Overlay */}
      {!adminHeader && mobileMenuOpen && (
        <div className="mobile-nav-overlay open" onClick={() => setMobileMenuOpen(false)}>
          <div className="mobile-nav-panel" onClick={(e) => e.stopPropagation()}>
            <NavLink 
              to="/" 
              className={({ isActive }) => isActive ? 'nav-link active' : 'nav-link'}
              onClick={() => setMobileMenuOpen(false)}
            >
              Trang chủ
            </NavLink>
            <NavLink 
              to="/rooms" 
              className={({ isActive }) => isActive ? 'nav-link active' : 'nav-link'}
              onClick={() => setMobileMenuOpen(false)}
            >
              Tìm phòng trọ
            </NavLink>
          </div>
        </div>
      )}
    </>
  );
};
