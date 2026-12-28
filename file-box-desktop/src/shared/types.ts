export type SharedFile = {
  id: string;
  name: string;
  size: number;
  mime: string;
  peer: string | null;
  source: string;
  uploadedAt?: string;
};

export type PeerState = {
  revision: number;
  name: string;
  port: number;
  warning: string | null;
  peers: { name: string; host: string; port: number; online: boolean }[];
  files: SharedFile[];
};

export type RemoteFile = {
  id: string;
  name: string;
  size: number;
  mime: string;
  uploadedAt: string;
};

export type RemoteState = {
  session: string;
  revision: number;
  url: string;
  hasToken: boolean;
  connected: boolean;
  realtimeConnected: boolean;
  busy: boolean;
  files: RemoteFile[];
  message: string | null;
  maxUploadBytes: number;
};
