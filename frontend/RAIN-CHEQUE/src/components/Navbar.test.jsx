import { render, screen, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Navbar from './Navbar';

const renderNavbar = () =>
  render(
    <MemoryRouter>
      <Navbar />
    </MemoryRouter>
  );

describe('Navbar Discover link', () => {
  beforeEach(() => localStorage.clear());

  it('links to /discover for logged-out users', () => {
    renderNavbar();
    expect(screen.getByRole('link', { name: /discover/i })).toHaveAttribute('href', '/discover');
  });

  it('is also present in the mobile menu', () => {
    renderNavbar();
    fireEvent.click(screen.getByRole('button', { name: /open menu/i }));
    const links = screen.getAllByRole('link', { name: /discover/i });
    expect(links).toHaveLength(2);
    links.forEach((l) => expect(l).toHaveAttribute('href', '/discover'));
  });
});
