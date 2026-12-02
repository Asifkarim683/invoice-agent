import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import { ApiClientError } from '../api/client';
import { categoriesApi } from '../api/endpoints';
import type { CategoryDto } from '../api/types';
import { Button } from '../components/Button';
import { TextInput } from '../components/Input';
import { Modal } from '../components/Modal';
import { EmptyState, ErrorBanner, Skeleton, useToast } from '../components/StateBlocks';

export function AdminCategoriesPage() {
  const queryClient = useQueryClient();
  const { showToast } = useToast();

  const [addOpen, setAddOpen] = useState(false);
  const [newName, setNewName] = useState('');
  const [newDesc, setNewDesc] = useState('');
  const [addError, setAddError] = useState<string | null>(null);
  const [adding, setAdding] = useState(false);

  const [editingId, setEditingId] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const [savingId, setSavingId] = useState<string | null>(null);

  const categoriesQuery = useQuery({
    queryKey: ['categories'],
    queryFn: () => categoriesApi.list(),
  });

  const handleAdd = async () => {
    const trimmed = newName.trim();
    if (trimmed.length < 2 || trimmed.length > 60) {
      setAddError('Category name must be between 2 and 60 characters.');
      return;
    }
    setAdding(true);
    setAddError(null);
    try {
      await categoriesApi.create({
        name: trimmed,
        description: newDesc.trim() || null,
      });
      setAddOpen(false);
      setNewName('');
      setNewDesc('');
      await queryClient.invalidateQueries({ queryKey: ['categories'] });
      showToast('success', 'Category created.');
    } catch (err) {
      if (err instanceof ApiClientError) {
        setAddError(err.message);
      } else {
        setAddError('Unable to create category.');
      }
    } finally {
      setAdding(false);
    }
  };

  const handleSaveRename = async (category: CategoryDto) => {
    const trimmed = editName.trim();
    if (trimmed.length < 2 || trimmed.length > 60) {
      showToast('error', 'Category name must be between 2 and 60 characters.');
      return;
    }
    setSavingId(category.id);
    try {
      await categoriesApi.update(category.id, { name: trimmed });
      setEditingId(null);
      await queryClient.invalidateQueries({ queryKey: ['categories'] });
      showToast('success', 'Category renamed.');
    } catch (err) {
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setSavingId(null);
    }
  };

  const handleToggleActive = async (category: CategoryDto) => {
    setSavingId(category.id);
    try {
      await categoriesApi.update(category.id, { isActive: !category.isActive });
      await queryClient.invalidateQueries({ queryKey: ['categories'] });
      showToast(
        'success',
        category.isActive ? 'Category deactivated.' : 'Category activated.'
      );
    } catch (err) {
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setSavingId(null);
    }
  };

  const err = categoriesQuery.error as ApiClientError | null;
  const categories = categoriesQuery.data ?? [];

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Categories</h1>
          <p className="text-muted">
            Manage expense categories ({categories.length} total,{' '}
            {categories.filter((c) => c.isActive).length} active).
          </p>
        </div>
        <Button
          variant="primary"
          onClick={() => {
            setNewName('');
            setNewDesc('');
            setAddError(null);
            setAddOpen(true);
          }}
        >
          Add category
        </Button>
      </div>

      {err ? (
        <ErrorBanner
          message={err.message}
          traceId={err.traceId}
          onRetry={() => void categoriesQuery.refetch()}
        />
      ) : null}

      <div className="card">
        {categoriesQuery.isLoading ? (
          <div className="stack-sm">
            <Skeleton height="44px" />
            <Skeleton height="44px" />
            <Skeleton height="44px" />
          </div>
        ) : categories.length === 0 ? (
          <EmptyState
            title="No categories"
            description="Create a category to classify expense line items."
            actionLabel="Add category"
            onAction={() => setAddOpen(true)}
          />
        ) : (
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>Name</th>
                  <th>Description</th>
                  <th>Status</th>
                  <th>Actions</th>
                </tr>
              </thead>
              <tbody>
                {categories.map((cat) => (
                  <tr key={cat.id}>
                    <td>
                      {editingId === cat.id ? (
                        <input
                          aria-label={`Rename ${cat.name}`}
                          className="input"
                          value={editName}
                          onChange={(e) => setEditName(e.target.value)}
                        />
                      ) : (
                        cat.name
                      )}
                    </td>
                    <td className="text-muted">{cat.description || '--'}</td>
                    <td>
                      <span className={`badge ${cat.isActive ? 'badge-success' : 'badge-neutral'}`}>
                        {cat.isActive ? 'Active' : 'Inactive'}
                      </span>
                    </td>
                    <td>
                      <div className="row">
                        {editingId === cat.id ? (
                          <>
                            <Button
                              variant="primary"
                              loading={savingId === cat.id}
                              onClick={() => void handleSaveRename(cat)}
                            >
                              Save
                            </Button>
                            <Button
                              variant="secondary"
                              onClick={() => setEditingId(null)}
                            >
                              Cancel
                            </Button>
                          </>
                        ) : (
                          <Button
                            variant="secondary"
                            onClick={() => {
                              setEditingId(cat.id);
                              setEditName(cat.name);
                            }}
                          >
                            Rename
                          </Button>
                        )}
                        <Button
                          variant="secondary"
                          loading={savingId === cat.id && editingId !== cat.id}
                          onClick={() => void handleToggleActive(cat)}
                        >
                          {cat.isActive ? 'Deactivate' : 'Activate'}
                        </Button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </div>

      <Modal
        open={addOpen}
        title="Add category"
        onClose={() => setAddOpen(false)}
        onConfirm={() => void handleAdd()}
        confirmLabel="Add category"
        confirmLoading={adding}
      >
        <TextInput
          label="Name"
          requiredLabel
          value={newName}
          onChange={(e) => setNewName(e.target.value)}
          error={addError}
          helperText="2 to 60 characters, unique."
        />
        <TextInput
          label="Description"
          value={newDesc}
          onChange={(e) => setNewDesc(e.target.value)}
        />
      </Modal>
    </div>
  );
}
