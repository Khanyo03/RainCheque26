import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { format } from 'date-fns';
import { vi } from 'vitest';
import EventInfoCard from './EventInfoCard';

const item = {
  id: 7,
  title: 'Rain Fest',
  category: 'Music',
  venueName: 'Dome Arena',
  startTime: '2030-05-01T18:30:00Z',
  minPrice: 150,
  detailsPath: '/events/7',
};

const renderCard = (props = {}, onClose = vi.fn()) => {
  render(
    <MemoryRouter>
      <EventInfoCard item={{ ...item, ...props }} onClose={onClose} />
    </MemoryRouter>
  );
  return onClose;
};

describe('EventInfoCard', () => {
  it('renders title, venue, local start time, category and price', () => {
    renderCard();
    const d = new Date(item.startTime);
    expect(screen.getByRole('heading', { name: 'Rain Fest' })).toBeInTheDocument();
    expect(screen.getByText('Dome Arena')).toBeInTheDocument();
    expect(screen.getByText('Music')).toBeInTheDocument();
    expect(screen.getByText(`${format(d, 'MMM dd, yyyy')} · ${format(d, 'hh:mm a')}`)).toBeInTheDocument();
    expect(screen.getByText('From R150')).toBeInTheDocument();
  });

  it('shows a zero price and omits the price line when null', () => {
    const { unmount } = render(
      <MemoryRouter>
        <EventInfoCard item={{ ...item, minPrice: 0 }} onClose={() => {}} />
      </MemoryRouter>
    );
    expect(screen.getByText('From R0')).toBeInTheDocument();
    unmount();
    renderCard({ minPrice: null });
    expect(screen.queryByText(/from r/i)).not.toBeInTheDocument();
  });

  it('links to the details path, falling back to /events/{id}', () => {
    const { unmount } = render(
      <MemoryRouter>
        <EventInfoCard item={item} onClose={() => {}} />
      </MemoryRouter>
    );
    expect(screen.getByRole('link', { name: /view event/i })).toHaveAttribute('href', '/events/7');
    unmount();
    renderCard({ id: 9, detailsPath: undefined });
    expect(screen.getByRole('link', { name: /view event/i })).toHaveAttribute('href', '/events/9');
  });

  it('calls onClose from the close button and on Escape', async () => {
    const onClose = renderCard();
    await userEvent.click(screen.getByRole('button', { name: /close event card/i }));
    expect(onClose).toHaveBeenCalledTimes(1);
    await userEvent.keyboard('{Escape}');
    expect(onClose).toHaveBeenCalledTimes(2);
  });

  it('renders without null/undefined text when optional fields are missing', () => {
    renderCard({ category: null, venueName: undefined, endTime: undefined, startTime: null, minPrice: undefined });
    const card = screen.getByTestId('event-info-card');
    expect(card.textContent).not.toMatch(/null|undefined|NaN/);
    expect(screen.queryByText('Music')).not.toBeInTheDocument();
  });
});
