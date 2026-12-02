import { useNavigate } from 'react-router-dom';
import { EmptyState } from '../components/StateBlocks';

export function ComingSoonPage({ title }: { title: string }) {
  const navigate = useNavigate();
  return (
    <div className="stack">
      <div className="page-header">
        <h1 className="h1">{title}</h1>
      </div>
      <div className="card">
        <EmptyState
          title={`${title} is scheduled for the next milestone`}
          description="Use the navigation links to upload, inspect, or review invoices."
          actionLabel="View invoices"
          onAction={() => navigate('/invoices')}
        />
      </div>
    </div>
  );
}
