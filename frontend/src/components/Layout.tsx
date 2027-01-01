import { useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';

export function Layout() {
  const { session, isAdmin, logout } = useAuth();
  const navigate = useNavigate();
  const [menuOpen, setMenuOpen] = useState(false);

  const handleLogout = () => {
    logout();
    navigate('/login', { replace: true });
  };

  const navItems = [
    { to: '/', label: 'Dashboard', end: true },
    { to: '/definitions', label: 'Export Definitions', end: false },
    { to: '/generate', label: 'Generate Now', end: false },
    { to: '/history', label: 'History', end: false },
    ...(isAdmin ? [{ to: '/users', label: 'Users', end: false }] : []),
  ];

  return (
    <div className="app-shell">
      <header className="mobile-header">
        <div className="brand">
          <span className="brand-dot" />
          <span>Growfin Export</span>
        </div>
        <button
          type="button"
          className="btn btn-secondary btn-sm"
          onClick={() => setMenuOpen((o) => !o)}
          aria-expanded={menuOpen}
          aria-label="Toggle navigation"
        >
          {menuOpen ? 'Close' : 'Menu'}
        </button>
      </header>

      <aside className={`sidebar ${menuOpen ? 'sidebar-open' : ''}`}>
        <div className="sidebar-brand">
          <span className="brand-dot" />
          <div>
            <div className="brand-title">Growfin</div>
            <div className="brand-sub">File Export System</div>
          </div>
        </div>

        <nav className="nav-list" aria-label="Primary">
          {navItems.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              onClick={() => setMenuOpen(false)}
              className={({ isActive }) => `nav-link ${isActive ? 'nav-link-active' : ''}`}
            >
              {item.label}
            </NavLink>
          ))}
        </nav>

        <div className="sidebar-footer">
          <div className="user-pill">
            <div className="user-name">{session?.username}</div>
            <span className={`role-tag ${isAdmin ? 'role-admin' : 'role-viewer'}`}>
              {session?.role}
            </span>
          </div>
          <button type="button" className="btn btn-secondary btn-full" onClick={handleLogout}>
            Sign out
          </button>
        </div>
      </aside>

      <main className="main-content">
        <Outlet />
      </main>
    </div>
  );
}
