import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import type { ReactNode } from 'react';
import { NavLink } from 'react-router-dom';
import { invoicesApi } from '../api/endpoints';
import { useAuth } from '../hooks/useAuth';
import { Button } from './Button';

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
        <div className="sidebar-brand">Invoice Agent</div>
        <nav className="sidebar-nav">
          <NavLink to="/" end className="nav-link" onClick={closeDrawer}>
            <span>Dashboard</span>
          </NavLink>
          <NavLink to="/upload" className="nav-link" onClick={closeDrawer}>
            <span>Upload</span>
          </NavLink>
          <NavLink to="/invoices" className="nav-link" onClick={closeDrawer}>
            <span>Invoices</span>
          </NavLink>

          {isReviewerOrAdmin ? (
            <>
              <NavLink to="/review" className="nav-link" onClick={closeDrawer}>
                <span>Review queue</span>
                {typeof reviewCount === 'number' && reviewCount > 0 ? (
                  <span className="nav-count-badge" aria-label={`${reviewCount} awaiting review`}>
                    {reviewCount}
                  </span>
                ) : null}
              </NavLink>
              <NavLink to="/reports" className="nav-link" onClick={closeDrawer}>
                <span>Reports</span>
              </NavLink>
            </>
          ) : null}

          {isAdmin ? (
            <>
              <div className="sidebar-section-label">Admin</div>
              <NavLink to="/admin/users" className="nav-link" onClick={closeDrawer}>
                <span>Users</span>
              </NavLink>
              <NavLink to="/admin/categories" className="nav-link" onClick={closeDrawer}>
                <span>Categories</span>
              </NavLink>
              <NavLink to="/admin/audit-log" className="nav-link" onClick={closeDrawer}>
                <span>Audit log</span>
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
              Menu
            </Button>
          </div>
          <div className="topbar-right">
            <span className="text-muted">
              {user?.fullName} ({user?.role})
            </span>
            <Button variant="secondary" loading={loggingOut} onClick={handleLogout}>
              Log out
            </Button>
          </div>
        </header>

        <main className="page-content">{children}</main>
      </div>
    </div>
  );
}
