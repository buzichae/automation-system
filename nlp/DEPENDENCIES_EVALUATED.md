# 실제 평가 환경의 의존성

Windows AMD64 / Python 3.13에서 사용한 패키지 메타데이터 기준입니다. 최종 배포의 법률 검토나 완성된 SBOM을 대신하지 않습니다.

- annotated-doc 0.0.5: MIT
- anyio 4.16.0: MIT
- click 8.5.0: BSD-3-Clause
- cloudpickle 3.1.2: BSD-3-Clause
- colorama 0.4.6: OSI Approved :: BSD License
- filelock 4.2.6: MIT
- fsspec 2026.9.0: BSD-3-Clause
- h11 0.16.0: MIT
- hf-xet 1.8.0: Apache-2.0
- httpcore2 2.16.0: BSD-3-Clause
- httpx2 2.16.0: BSD-3-Clause
- huggingface_hub 2.4.0: Apache-2.0
- idna 3.20: BSD-3-Clause
- Jinja2 3.1.6: OSI Approved :: BSD License
- joblib 1.6.0: BSD-3-Clause
- markdown-it-py 4.2.0: OSI Approved :: MIT License
- MarkupSafe 3.0.4: BSD-3-Clause
- mdurl 0.1.2: OSI Approved :: MIT License
- mpmath 1.3.0: BSD
- narwhals 2.28.0: MIT
- networkx 3.7: BSD-3-Clause
- numpy 2.5.4: BSD-3-Clause AND 0BSD AND MIT AND Zlib AND CC0-1.0
- packaging 26.3: Apache-2.0 OR BSD-2-Clause
- Pygments 2.21.0: BSD-2-Clause
- PyYAML 6.0.3: MIT
- regex 2026.9.29: Apache-2.0 AND CNRI-Python
- rich 15.0.0: MIT
- safetensors 0.8.0: OSI Approved :: Apache Software License
- scikit-learn 1.9.1: BSD-3-Clause
- scipy 1.18.1: Copyright (c) 2001-2002 Enthought, Inc. 2003, SciPy Developers.
- sentence-transformers 5.7.0: Apache-2.0
- setuptools 84.2.1: MIT
- shellingham 1.5.4: ISC License
- sympy 1.14.0: BSD
- threadpoolctl 3.7.0: BSD-3-Clause
- tokenizers 0.23.3: OSI Approved :: Apache Software License
- torch 2.15.0: Apache-2.0 AND Apache-2.0 WITH LLVM-exception AND BSD-2-Clause AND BSD-3-Clause AND BSL-1.0 AND ISC AND MIT AND Zlib
- tqdm 4.70.1: MPL-2.0 AND MIT
- transformers 5.22.1: Apache 2.0 License
- truststore 0.10.5: MIT
- typer 0.27.3: MIT
- typing_extensions 4.16.0: PSF-2.0

모델: intfloat/multilingual-e5-small, 모델 카드 MIT, revision 614241f622f53c4eeff9890bdc4f31cfecc418b3.
의존성은 전역 설치하지 않고 임시 격리 폴더에 배치했습니다. PyTorch C++ 개발용 include/cmake 파일은 이번 추론 평가에서 제외했습니다.
requirements-evaluated-windows-py313.txt의 해시는 Windows CPython 3.13용입니다. macOS에서 그대로 사용할 수 없습니다.
