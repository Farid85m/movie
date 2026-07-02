import requests
import json

# =====================================================================
# 🔴 BURANI DƏYİŞ: Firebase Web Config məlumatlarını daxil et
# =====================================================================
FIREBASE_PROJECT_ID = "diziflixx-fecf0"  # Sənin Firebase layihə ID-n
FIREBASE_API_KEY = "BURA_ÖZ_API_KEY_KODUNU_YAPIŞDIR"  # Bayaq HTML-ə yazdığın uzun apiKey

# =====================================================================
# 🔵 Proxy və Brauzer Ayarları (Bloklanmamaq Üçün)
# =====================================================================
proxies = {
    "http": None,
    "https": None
}

headers = {
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
}

# Sınaq üçün nümunə film məlumatları (Firebase-ə gedəcək filmlər)
demo_movies = [
    {
        "id": "m1",
        "title": "Arthur Morgan: The Outlaw",
        "category": "action",
        "year": "2026",
        "rating": "9.5",
        "duration": "2h 10m",
        "description": "Vəhşi qərbin son günlərində sağ qalmağa çalışan bir quldurun hekayəsi.",
        "poster": "https://images.unsplash.com/photo-1536440136628-849c177e76a1?w=500",
        "videoUrl": "https://www.w3schools.com/html/mov_bbb.mp4"
    },
    {
        "id": "m2",
        "title": "Leon S. Kennedy: Raccoon City",
        "category": "horror",
        "year": "2025",
        "rating": "8.8",
        "duration": "1h 55m",
        "description": "Zombi epidemiyasının ortasında qalan xüsusi agentin qorxu dolu macərası.",
        "poster": "https://images.unsplash.com/photo-1509198397868-475647b2a1e5?w=500",
        "videoUrl": "https://www.w3schools.com/html/movie.mp4"
    }
]

def upload_to_firebase(movie):
    """Məlumatları birbaşa Firebase Firestore REST API vasitəsilə bazaya yükləyir"""
    url = f"https://firestore.googleapis.com/v1/projects/{FIREBASE_PROJECT_ID}/databases/(default)/documents/movies?documentId={movie['id']}&key={FIREBASE_API_KEY}"
    
    firestore_data = {
        "fields": {
            "id": {"stringValue": movie["id"]},
            "title": {"stringValue": movie["title"]},
            "category": {"stringValue": movie["category"]},
            "year": {"stringValue": movie["year"]},
            "rating": {"stringValue": movie["rating"]},
            "duration": {"stringValue": movie["duration"]},
            "description": {"stringValue": movie["description"]},
            "poster": {"stringValue": movie["poster"]},
            "videoUrl": {"stringValue": movie["videoUrl"]}
        }
    }
    
    try:
        response = requests.post(url, json=firestore_data, headers=headers, proxies=proxies)
        if response.status_code == 200:
            print(f"✅ Uğurlu: '{movie['title']}' Firebase bazasına əlavə edildi!")
        else:
            print(f"❌ Xəta baş verdi: {response.status_code} - {response.text}")
    except Exception as e:
        print(f"💥 Bağlantı xətası: {e}")

# Botu işə salırıq
if __name__ == "__main__":
    print("🚀 Diziflix Botu işə düşdü. Filmlər Firebase-ə yüklənir...")
    for movie in demo_movies:
        upload_to_firebase(movie)
    print("🏁 İş tamamlandı! İndi Netlify saytını yeniləyib (F5) yoxlaya bilərsən.")