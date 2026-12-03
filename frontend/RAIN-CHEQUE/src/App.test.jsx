import React from 'react';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { vi } from 'vitest';

vi.mock('./components/Navbar', () => ({ default: () => <nav data-testid="navbar" /> }));
vi.mock('./pages/EventDiscoveryPage', () => ({
  default: () => <div data-testid="discovery-page">Discovery</div>,
}));

import App from './App';

describe('App routing', () => {
  it('renders the lazy-loaded discovery page at /discover', async () => {
    render(
      <MemoryRouter initialEntries={['/discover']}>
        <App />
      </MemoryRouter>
    );
    expect(await screen.findByTestId('discovery-page')).toBeInTheDocument();
  });
});
