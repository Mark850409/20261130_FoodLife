# 食刻健康 FoodLife 2.4.2

這是 FoodLife 原生 Android 專案的 2.4.2 版。支援 Android 8.0 以上。包含飲食日記、餐點搜尋與收藏、體重紀錄、折線報表、Excel 匯出，以及離線和 LiteLLM 拍照辨識。

## 手機安裝

已有 FoodLife 的手機可開啟下載頁提供的已簽署 APK 直接更新，保留原有資料。

[FoodLife Android 下載頁](https://chatgpt.com/space/page_6097f122cad8819195933c25a11efc97)

離線辨識可直接使用。使用伺服器辨識時，在 App 的「設定 → 拍照 AI」填入 LiteLLM 的 HTTPS 網址、支援圖片與 JSON Schema 的模型名稱，以及有權使用該模型的 LiteLLM API 金鑰。每張照片會在確認後送到你設定的伺服器。

## 專案內容

- `src/app/foodlife/` 包含 Android Java 原始碼。
- `AndroidManifest.xml` 定義 App 權限、活動與版本。
- `res/` 包含圖示、介面樣式、內建餐點與營養資料。
- `assets/` 包含離線辨識模型、標籤對應與授權說明。
- `build.sh` 下載固定版本的編譯器和 LiteRT 執行庫，核對 SHA-256 後建置 APK。

## 從原始碼建置

使用 Linux、macOS，或在 Windows 的 WSL 中使用 Linux 版 Android SDK。需要 Java 17 以上、Bash、curl、zip、unzip 和 shasum。使用 Android Studio 的 SDK Manager 安裝 **Android SDK Platform 35** 和 **Android SDK Build-Tools 35.0.0**，並設定 `ANDROID_SDK_ROOT` 或 `ANDROID_HOME` 指向 SDK。第一回建置需要連線到 Google Maven 和 Maven Central。

在解壓縮後的專案目錄執行以下指令。

```sh
bash build.sh
```

腳本會建置 ARM64 與 ARM32 版本，輸出 `build/FoodLife-local.apk`。需要 x86_64 模擬器版本時，可執行 `FOODLIFE_ABIS=x86_64 bash build.sh`。

本機建置使用腳本在 `build/` 產生的本機測試憑證，適合在測試手機或模擬器安裝。原有 FoodLife 的更新請使用下載頁提供的已簽署 APK。壓縮檔含 App 內建資料與模型，個人的飲食紀錄、LiteLLM 金鑰和原版簽署私鑰都留在原處。

## 資料來源

台灣食品營養成分、USDA 熟小麥麵參考資料與離線模型來源分別見下方連結及 `assets/recognition_notices.txt`。連鎖餐點資料的來源位於 `res/raw/food_catalog.tsv` 對應欄位。

- [食藥署食品營養成分資料集](https://data.gov.tw/dataset/8543)
- [USDA FoodData Central 熟麵參考資料](https://fdc.nal.usda.gov/food-details/169737/nutrients)
