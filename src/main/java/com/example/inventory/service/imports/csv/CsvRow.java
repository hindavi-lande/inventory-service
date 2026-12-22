package com.example.inventory.service.imports.csv;

import java.util.List;

public record CsvRow(int rowNumber, List<String> values) {
}
