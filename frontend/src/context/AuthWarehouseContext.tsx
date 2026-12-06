import React, { createContext, useContext, useMemo, useState } from 'react';

interface JwtClaims {
  sub?: string;
  roles?: string[];
  authorized_warehouses?: number[];
}

interface AuthWarehouseContextValue {
  token: string;
  setToken: (token: string) => void;
  subject: string | null;
  roles: string[];
  authorizedWarehouses: number[];
  activeWarehouseId: number | null;
  setActiveWarehouseId: (id: number) => void;
}

const AuthWarehouseContext = createContext<AuthWarehouseContextValue | null>(null);

function decodeJwtPayload(token: string): JwtClaims {
  const parts = token.split('.');
  if (parts.length < 2) {
    return {};
  }
  try {
    const base64 = parts[1].replace(/-/g, '+').replace(/_/g, '/');
    const json = atob(base64);
    return JSON.parse(json) as JwtClaims;
  } catch {
    return {};
  }
}

export function AuthWarehouseProvider({ children }: { children: React.ReactNode }) {
  const [token, setTokenState] = useState<string>(() => localStorage.getItem('nexus_jwt') || '');
  const claims = useMemo(() => decodeJwtPayload(token), [token]);
  const authorizedWarehouses = useMemo(
    () => (Array.isArray(claims.authorized_warehouses) ? claims.authorized_warehouses.map(Number) : [1]),
    [claims.authorized_warehouses],
  );
  const [selectedWarehouseId, setSelectedWarehouseId] = useState<number | null>(null);

  const activeWarehouseId = useMemo(() => {
    if (selectedWarehouseId !== null && authorizedWarehouses.includes(selectedWarehouseId)) {
      return selectedWarehouseId;
    }
    return authorizedWarehouses[0] ?? 1;
  }, [authorizedWarehouses, selectedWarehouseId]);

  const setToken = (next: string) => {
    const trimmed = next.trim();
    if (trimmed) {
      localStorage.setItem('nexus_jwt', trimmed);
    } else {
      localStorage.removeItem('nexus_jwt');
    }
    setTokenState(trimmed);
  };

  const value: AuthWarehouseContextValue = {
    token,
    setToken,
    subject: claims.sub || null,
    roles: Array.isArray(claims.roles) ? claims.roles : [],
    authorizedWarehouses,
    activeWarehouseId,
    setActiveWarehouseId: setSelectedWarehouseId,
  };

  return <AuthWarehouseContext.Provider value={value}>{children}</AuthWarehouseContext.Provider>;
}

// eslint-disable-next-line react-refresh/only-export-components
export function useAuthWarehouse() {
  const ctx = useContext(AuthWarehouseContext);
  if (!ctx) {
    throw new Error('useAuthWarehouse must be used inside AuthWarehouseProvider');
  }
  return ctx;
}
