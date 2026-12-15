import React from 'react';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

const auth = vi.hoisted(() => ({ isAuthenticated: false, user: null }));

vi.mock('./components/Navbar', () => ({ default: () => <nav data-testid="navbar" /> }));
vi.mock('./pages/EventDiscoveryPage', () => ({
  default: () => <div data-testid="discovery-page">Discovery</div>,
}));
vi.mock('./pages/DashboardPage', () => ({
  default: () => <div data-testid="dashboard-page">Dashboard</div>,
}));
vi.mock('./pages/AdminTicketScannerPage', () => ({
  default: () => <div data-testid="scanner-page">Scanner</div>,
}));
vi.mock('./context/AuthContext', () => ({
  useAuth: () => ({
    isAuthenticated: auth.isAuthenticated,
    user: auth.user,
    setRedirectPath: vi.fn(),
  }),
}));

import App from './App';

function renderAt(path) {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <App />
    </MemoryRouter>
  );
}

describe('App routing', () => {
  beforeEach(() => {
    auth.isAuthenticated = false;
    auth.user = null;
  });

  it('renders the lazy-loaded discovery page at /discover', async () => {
    renderAt('/discover');
    expect(await screen.findByTestId('discovery-page')).toBeInTheDocument();
  });

  describe.each(['/admin/scanner', '/admin/events/5/scanner'])('scanner route %s', (path) => {
    it('redirects customers away from the scanner', async () => {
      auth.isAuthenticated = true;
      auth.user = { id: 3, role: 'USER' };

      renderAt(path);

      expect(await screen.findByTestId('dashboard-page')).toBeInTheDocument();
      expect(screen.queryByTestId('scanner-page')).not.toBeInTheDocument();
    });

    it('opens the scanner for event admins', async () => {
      auth.isAuthenticated = true;
      auth.user = { id: 2, role: 'VENUE_ADMIN' };

      renderAt(path);

      expect(await screen.findByTestId('scanner-page')).toBeInTheDocument();
    });
  });
});
