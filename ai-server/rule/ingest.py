import re


# 1) 법령 파일 읽기
def read_doc(file_name):
    # 파일 열기
    file = open("rule/law/" + file_name, encoding="utf-8")
    # 글을 읽어서 한 줄씩 나누기
    lines = file.read().split("\n")
    # 파일 닫기
    file.close()
    # 줄 목록 돌려주기
    return lines


# 2) 조항별로 나누기
def split_article(lines):
    # 조항을 담을 빈 목록
    articles = []
    # 앞의 3줄(이름, 시행일, 주소)은 빼고 한 줄씩 보기
    for line in lines[3:]:
        # "제1조"처럼 시작하는 줄이면 새 조항
        if re.match("제[0-9]+조", line):
            # 여는 괄호 앞 = 조항 번호
            no = line.split("(")[0]
            # 괄호 안 = 제목
            title = line.split("(")[1].split(")")[0]
            # 목록에 새 조항 넣기
            articles.append({"no": no, "title": title, "text": line})
        # 빈 줄이 아니면 마지막 조항에 이어 붙이기
        elif line != "":
            articles[-1]["text"] += "\n" + line
    # 조항 목록 돌려주기
    return articles

# 3) 필요 없는 표시 지우기
def clean_text(text):
    # <개정 ...>, <신설 ...> 지우기
    text = re.sub("<.*?>", "", text)
    # [전문개정 ...], [본조신설 ...] 지우기
    text = re.sub(r"\[.*?\]", "", text)
    # 앞뒤 빈칸을 떼고 돌려주기
    return text.strip()

# 4) 조항을 ①②③으로 나누기
def split_part(text):
    # 조각을 담을 빈 목록
    parts = []
    # 한 줄씩 보기
    for line in text.split("\n"):
        # 첫 줄이거나 ①②③으로 시작하면 새 조각
        if parts == [] or re.match("[①-⑮]", line):
            parts.append(line)
        # 아니면 마지막 조각에 이어 붙이기
        else:
            parts[-1] += "\n" + line
    # 조각 목록 돌려주기
    return parts

# 4) 이 파일을 실행하면 결과 보기
if __name__ == "__main__":
    lines = read_doc("refund_law.txt")
    articles = split_article(lines)
    print(lines[0], lines[1], len(articles))
    print(articles[0]["no"], articles[0]["title"])
    print(articles[-1]["no"], articles[-1]["title"])
    # 첫 조항을 깨끗하게 한 글 보기
    print(clean_text(articles[0]["text"]))
    # 제4조를 깨끗하게 하고 나누기 (0부터 세고 제2조의2 등이 있어서 9번)
    parts = split_part(clean_text(articles[9]["text"]))
    # 조각 개수 보기
    print(len(parts))
    # 조각마다 앞 30글자만 보기
    for part in parts:
        print(part[:30])