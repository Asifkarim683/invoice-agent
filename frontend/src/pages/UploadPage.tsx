import { useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ApiClientError } from '../api/client';
import { invoicesApi } from '../api/endpoints';
import type { InvoiceDetailDto, InvoiceStatus, UploadResultDto } from '../api/types';
import { StatusBadge } from '../components/Badge';
import { Button } from '../components/Button';
import { UploadCloudIcon } from '../components/Icons';
import { ErrorBanner, useToast } from '../components/StateBlocks';
import { formatBytes } from '../utils/format';

const MAX_FILES_PER_BATCH = 10;
const MAX_FILE_BYTES = 10 * 1024 * 1024;
const ALLOWED_MIME_TYPES = new Set(['application/pdf', 'image/png', 'image/jpeg']);
const ALLOWED_EXTENSIONS = ['.pdf', '.png', '.jpg', '.jpeg'];

interface InvalidSelection {
  name: string;
  reason: string;
}

function isAllowedType(file: File): boolean {
  if (ALLOWED_MIME_TYPES.has(file.type.toLowerCase())) {
    return true;
  }
  const lower = file.name.toLowerCase();
  return ALLOWED_EXTENSIONS.some((ext) => lower.endsWith(ext));
}

export function UploadPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { showToast } = useToast();
  const inputRef = useRef<HTMLInputElement>(null);

  const [selectedFiles, setSelectedFiles] = useState<File[]>([]);
  const [invalidFiles, setInvalidFiles] = useState<InvalidSelection[]>([]);
  const [dragging, setDragging] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [results, setResults] = useState<UploadResultDto[]>([]);
  const [uploadError, setUploadError] = useState<{ message: string; traceId: string | null } | null>(null);
  const [retryingFilename, setRetryingFilename] = useState<string | null>(null);
  const notifiedFinishedRef = useRef(false);

  const addFiles = (incoming: FileList | File[]) => {
    const incomingArr = Array.from(incoming);
    if (incomingArr.length === 0) return;

    const nextValid = [...selectedFiles];
    const nextInvalid: InvalidSelection[] = [];

    for (const file of incomingArr) {
      if (nextValid.length >= MAX_FILES_PER_BATCH) {
        nextInvalid.push({
          name: file.name,
          reason: `Maximum ${MAX_FILES_PER_BATCH} files per batch.`,
        });
        continue;
      }
      if (!isAllowedType(file)) {
        nextInvalid.push({
          name: file.name,
          reason: 'Unsupported file type. Upload PDF, PNG, or JPG files.',
        });
        continue;
      }
      if (file.size <= 0) {
        nextInvalid.push({
          name: file.name,
          reason: 'File is empty.',
        });
        continue;
      }
      if (file.size > MAX_FILE_BYTES) {
        nextInvalid.push({
          name: file.name,
          reason: 'File exceeds the 10 MB limit.',
        });
        continue;
      }
      nextValid.push(file);
    }

    setSelectedFiles(nextValid);
    setInvalidFiles(nextInvalid);
  };

  const acceptedIds = results
    .filter((r) => r.accepted && r.invoiceId)
    .map((r) => r.invoiceId as string);

  const statusPollQuery = useQuery({
    queryKey: ['upload-status-poll', acceptedIds],
    queryFn: async () => {
      const details = await Promise.all(
        acceptedIds.map(async (id) => {
          try {
            return await invoicesApi.detail(id);
          } catch {
            return null;
          }
        })
      );
      const map: Record<string, InvoiceDetailDto> = {};
      for (const item of details) {
        if (item) map[item.id] = item;
      }
      return map;
    },
    enabled: acceptedIds.length > 0,
    refetchInterval: (query) => {
      const data = query.state.data;
      if (!data) return 2000;
      const anyProcessing = acceptedIds.some((id) => {
        const st = data[id]?.status;
        return !st || st === 'UPLOADED' || st === 'PROCESSING';
      });
      return anyProcessing ? 2000 : false;
    },
  });

  const allAcceptedFinished =
    acceptedIds.length > 0 &&
    Boolean(statusPollQuery.data) &&
    acceptedIds.every((id) => {
      const st = statusPollQuery.data?.[id]?.status;
      return st && st !== 'UPLOADED' && st !== 'PROCESSING';
    });

  useEffect(() => {
    if (allAcceptedFinished && !notifiedFinishedRef.current) {
      notifiedFinishedRef.current = true;
      void queryClient.invalidateQueries({ queryKey: ['invoices'] });
      void queryClient.invalidateQueries({ queryKey: ['dashboard-summary'] });
      void queryClient.invalidateQueries({ queryKey: ['dashboard-recent-invoices'] });
      void queryClient.invalidateQueries({ queryKey: ['review-queue'] });
      void queryClient.invalidateQueries({ queryKey: ['review-queue-count'] });
      showToast('success', 'All uploaded invoices finished processing.');
    }
  }, [allAcceptedFinished, queryClient, showToast]);

  const handleUpload = async () => {
    if (selectedFiles.length === 0) return;
    setUploading(true);
    setUploadError(null);
    notifiedFinishedRef.current = false;
    try {
      const res = await invoicesApi.upload(selectedFiles);
      setResults(res);
      setInvalidFiles([]);
      const acceptedCount = res.filter((r) => r.accepted).length;
      if (acceptedCount > 0) {
        setSelectedFiles([]);
        showToast('success', `${acceptedCount} file(s) accepted for processing.`);
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        setUploadError({ message: err.message, traceId: err.traceId });
      } else {
        setUploadError({ message: 'Upload failed. Please try again.', traceId: null });
      }
    } finally {
      setUploading(false);
    }
  };

  const handleRetrySingleFile = async (filename: string) => {
    const file = selectedFiles.find((f) => f.name === filename);
    if (!file) {
      inputRef.current?.click();
      return;
    }
    setRetryingFilename(filename);
    try {
      const res = await invoicesApi.upload([file]);
      const retried = res[0];
      if (retried) {
        setResults((prev) =>
          prev.map((item) => (item.filename === filename ? retried : item))
        );
        if (retried.accepted) {
          setSelectedFiles((prev) => prev.filter((f) => f.name !== filename));
        }
      }
    } catch (err) {
      if (err instanceof ApiClientError) {
        showToast('error', err.message);
      }
    } finally {
      setRetryingFilename(null);
    }
  };

  const handleClear = () => {
    setSelectedFiles([]);
    setInvalidFiles([]);
    setResults([]);
    setUploadError(null);
    notifiedFinishedRef.current = false;
    if (inputRef.current) {
      inputRef.current.value = '';
    }
  };

  return (
    <div className="stack">
      <div className="page-header">
        <div>
          <h1 className="h1">Upload invoices</h1>
          <p className="text-muted">
            Upload up to 10 PDF, PNG, or JPG invoices per batch (max 10 MB each).
          </p>
        </div>
        {allAcceptedFinished ? (
          <Button variant="primary" onClick={() => navigate('/invoices')}>
            View invoices
          </Button>
        ) : null}
      </div>

      {uploadError ? (
        <ErrorBanner
          message={uploadError.message}
          traceId={uploadError.traceId}
          onRetry={() => void handleUpload()}
        />
      ) : null}

      <div className="card card-lg stack">
        <div
          className={`dropzone ${dragging ? 'dragging' : ''}`}
          onDragOver={(e) => {
            e.preventDefault();
            setDragging(true);
          }}
          onDragLeave={() => setDragging(false)}
          onDrop={(e) => {
            e.preventDefault();
            setDragging(false);
            if (e.dataTransfer.files) {
              addFiles(e.dataTransfer.files);
            }
          }}
        >
          <div className="dropzone-icon-badge" aria-hidden="true">
            <UploadCloudIcon size={24} />
          </div>
          <p className="h3">Drop invoice files here</p>
          <div className="dropzone-hints">
            <span className="badge badge-neutral">PDF / PNG / JPG</span>
            <span className="badge badge-neutral">Max 10 MB</span>
            <span className="badge badge-neutral">Up to 10 files</span>
          </div>
          <input
            ref={inputRef}
            type="file"
            multiple
            accept=".pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg"
            aria-label="Choose invoice files"
            style={{ display: 'none' }}
            onChange={(e) => {
              if (e.target.files) {
                addFiles(e.target.files);
                e.target.value = '';
              }
            }}
          />
          <Button variant="secondary" onClick={() => inputRef.current?.click()}>
            Choose files
          </Button>
        </div>

        {invalidFiles.length > 0 ? (
          <div className="banner banner-error" role="alert">
            <div className="stack-sm">
              <strong>Some files were skipped:</strong>
              {invalidFiles.map((item, idx) => (
                <span key={`${item.name}-${idx}`}>
                  {item.name}: {item.reason}
                </span>
              ))}
            </div>
          </div>
        ) : null}

        {selectedFiles.length > 0 ? (
          <div className="stack">
            <h2 className="h2">Selected files ({selectedFiles.length})</h2>
            <div className="table-wrap">
              <table className="data-table">
                <thead>
                  <tr>
                    <th>File name</th>
                    <th>Type</th>
                    <th className="num">Size</th>
                    <th>Action</th>
                  </tr>
                </thead>
                <tbody>
                  {selectedFiles.map((file, idx) => (
                    <tr key={`${file.name}-${idx}`}>
                      <td>{file.name}</td>
                      <td>{file.type || 'unknown'}</td>
                      <td className="num">{formatBytes(file.size)}</td>
                      <td>
                        <Button
                          variant="ghost"
                          aria-label={`Remove ${file.name}`}
                          onClick={() =>
                            setSelectedFiles((prev) => prev.filter((_, i) => i !== idx))
                          }
                        >
                          Remove
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <div className="row">
              <Button variant="primary" loading={uploading} onClick={() => void handleUpload()}>
                Upload
              </Button>
              <Button variant="secondary" disabled={uploading} onClick={handleClear}>
                Clear all
              </Button>
            </div>
          </div>
        ) : null}
      </div>

      {results.length > 0 ? (
        <div className="card stack">
          <div className="page-header">
            <div className="stack-sm">
              <h2 className="h2">Upload results</h2>
              {acceptedIds.length > 0 && !allAcceptedFinished ? (
                <span className="text-small text-muted">
                  Processing {acceptedIds.length} accepted invoice{acceptedIds.length === 1 ? '' : 's'}...
                </span>
              ) : null}
            </div>
            <Button variant="secondary" onClick={() => navigate('/invoices')}>
              View invoices
            </Button>
          </div>
          <div className="table-wrap">
            <table className="data-table">
              <thead>
                <tr>
                  <th>File name</th>
                  <th>Result</th>
                  <th>Status / details</th>
                  <th>Link</th>
                </tr>
              </thead>
              <tbody>
                {results.map((res, idx) => {
                  const polled: InvoiceStatus | undefined = res.invoiceId
                    ? statusPollQuery.data?.[res.invoiceId]?.status
                    : undefined;
                  return (
                    <tr key={`${res.filename}-${idx}`}>
                      <td>{res.filename}</td>
                      <td>
                        {res.accepted ? (
                          <span className="badge badge-success">Accepted</span>
                        ) : (
                          <span className="badge badge-danger">Rejected</span>
                        )}
                      </td>
                      <td>
                        {res.accepted ? (
                          <StatusBadge status={polled ?? 'PROCESSING'} />
                        ) : (
                          <span>{res.reason || 'File was rejected.'}</span>
                        )}
                      </td>
                      <td>
                        {res.accepted && res.invoiceId ? (
                          <Link to={`/invoices/${res.invoiceId}`}>Open invoice</Link>
                        ) : (
                          <Button
                            variant="secondary"
                            loading={retryingFilename === res.filename}
                            onClick={() => void handleRetrySingleFile(res.filename)}
                          >
                            Retry
                          </Button>
                        )}
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </div>
      ) : null}
    </div>
  );
}
