export interface ImportStats {
  rowsRead: number;
  rowsImported: number;
  rowsSkipped: number;
  elapsedMillis: number;
}

export interface StagedProductRow {
  id: number;
  sku: string;
  name: string;
  category: string;
  price: number;
  stockQuantity: number;
  sourceFile: string;
  importedAt: string;
}
