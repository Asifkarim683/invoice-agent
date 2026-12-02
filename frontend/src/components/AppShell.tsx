import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { NavLink } from 'react-router-dom';
import { invoicesApi } from '../api/endpoints';
import { useAuth } from '../hooks/useAuth';
import { Button } from './Button';
import {
  AuditIcon,
  CategoriesIcon,
  DashboardIcon,
  InvoicesIcon,
  LogoutIcon,
  MenuIcon,
  ReportsIcon,
  ReviewIcon,
  UploadCloudIcon,
  UsersIcon,
} from './Icons';

function getInitials(fullName?: string | null): string {
  const parts = (fullName ?? '')
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (parts.length === 0) return 'U';
  if (parts.length === 1) return parts[0].slice(0, 2).toUpperCase();
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function AppShell({ children }: { children: ReactNode }) {
  const { user, logout } = useAuth();
  const [drawerOpen, setDrawerOpen] = useState(false);
  const [loggingOut, setLoggingOut] = useState(false);

  const isReviewerOrAdmin = user?.role === 'REVIEWER' || user?.role === 'ADMIN';
  const isAdmin = user?.role === 'ADMIN';

  const reviewCountQuery = useQuery({
    queryKey: ['review-queue-count'],
    queryFn: () => invoicesApi.list({ page: 0, size: 1, status: 'NEEDS_REVIEW' }),
    enabled: isReviewerOrAdmin,
    refetchInterval: 30000,
  });

  const reviewCount = reviewCountQuery.data?.totalElements;

  const handleLogout = async () => {
    setLoggingOut(true);
    try {
      await logout();
    } finally {
      setLoggingOut(false);
    }
  };

  const closeDrawer = () => setDrawerOpen(false);

  useEffect(() => {
    if (!drawerOpen) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setDrawerOpen(false);
      }
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [drawerOpen]);

  return (
    <div className="app-shell">
      {drawerOpen ? (
        <div
          className="sidebar-backdrop"
          aria-hidden="true"
          onClick={closeDrawer}
        />
      ) : null}

      <aside className={`sidebar ${drawerOpen ? 'open' : ''}`} aria-label="Main navigation">
        <div className="sidebar-brand">
          <span className="brand-mark" aria-hidden="true">
            <InvoicesIcon size={18} />
          </span>
          <span className="brand-title">Invoice Agent</span>
        </div>
        <nav className="sidebar-nav">
          <NavLink to="/" end className="nav-link" title="Dashboard" onClick={closeDrawer}>
            <DashboardIcon size={18} />
            <span className="nav-label">Dashboard</span>
          </NavLink>
          <NavLink to="/upload" className="nav-link" title="Upload" onClick={closeDrawer}>
            <UploadCloudIcon size={18} />
            <span className="nav-label">Upload</span>
          </NavLink>
          <NavLink to="/invoices" className="nav-link" title="Invoices" onClick={closeDrawer}>
            <InvoicesIcon size={18} />
            <span className="nav-label">Invoices</span>
          </NavLink>

          {isReviewerOrAdmin ? (
            <>
              <NavLink to="/review" className="nav-link" title="Review queue" onClick={closeDrawer}>
                <ReviewIcon size={18} />
                <span className="nav-label">Review queue</span>
                {typeof reviewCount === 'number' && reviewCount > 0 ? (
                  <span className="nav-count-badge" aria-label={`${reviewCount} awaiting review`}>
                    {reviewCount}
                  </span>
                ) : null}
              </NavLink>
              <NavLink to="/reports" className="nav-link" title="Reports" onClick={closeDrawer}>
                <ReportsIcon size={18} />
                <span className="nav-label">Reports</span>
              </NavLink>
            </>
          ) : null}

          {isAdmin ? (
            <>
              <div className="sidebar-section-label">Admin</div>
              <NavLink to="/admin/users" className="nav-link" title="Users" onClick={closeDrawer}>
                <UsersIcon size={18} />
                <span className="nav-label">Users</span>
              </NavLink>
              <NavLink to="/admin/categories" className="nav-link" title="Categories" onClick={closeDrawer}>
                <CategoriesIcon size={18} />
                <span className="nav-label">Categories</span>
              </NavLink>
              <NavLink to="/admin/audit-log" className="nav-link" title="Audit log" onClick={closeDrawer}>
                <AuditIcon size={18} />
                <span className="nav-label">Audit log</span>
              </NavLink>
            </>
          ) : null}
        </nav>
      </aside>

      <div className="main-column">
        <header className="topbar">
          <div className="topbar-left">
            <Button
              variant="secondary"
              className="menu-toggle"
              aria-label="Open navigation menu"
              aria-expanded={drawerOpen}
              onClick={() => setDrawerOpen((prev) => !prev)}
            >
              <MenuIcon size={16} />
              <span>Menu</span>
            </Button>
            <span className="topbar-mobile-brand">Invoice Agent</span>
          </div>
          <div className="topbar-right">
            <div className="user-chip">
              <span className="user-avatar" data-testid="user-avatar" aria-hidden="true">
                {getInitials(user?.fullName)}
              </span>
              <span className="user-name">{user?.fullName}</span>
              <span
                className={`badge ${
                  user?.role === 'ADMIN'
                    ? 'badge-primary-soft'
                    : user?.role === 'REVIEWER'
                      ? 'badge-info'
                      : 'badge-neutral'
                }`}
                data-testid="user-role-pill"
              >
                {user?.role}
              </span>
            </div>
            <Button variant="secondary" loading={loggingOut} onClick={handleLogout}>
              <LogoutIcon size={16} />
              <span>Log out</span>
            </Button>
          </div>
        </header>

        <main className="page-content">{children}</main>
      </div>
    </div>
  );
}
