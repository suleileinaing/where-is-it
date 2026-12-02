package com.cookandroid.photoviewer;

import android.widget.AutoCompleteTextView;

final class ObjectClasses {
    private ObjectClasses() { }

    static String read(AutoCompleteTextView input) {
        String value = normalizeClass(input.getText().toString());
        for (String item : input.getResources().getStringArray(R.array.object_classes)) {
            if (normalizeClass(item).equals(value)) {
                input.setError(null);
                return value;
            }
        }
        input.setError("지원하는 물건을 선택하거나 입력해 주세요.");
        return null;
    }

    private static String normalizeClass(String value) {
        value = value.trim().toLowerCase(java.util.Locale.ROOT);
        int open = value.lastIndexOf('(');
        if (open >= 0 && value.endsWith(")")) value = value.substring(open + 1, value.length() - 1);
        switch (value) {
            case "병": return "bottle";
            case "휴대폰": case "핸드폰": case "phone": return "cell phone";
            case "노트북": return "laptop";
            case "컵": return "cup";
            case "책": return "book";
            case "꽃병": return "vase";
            default: return value;
        }
    }

}
